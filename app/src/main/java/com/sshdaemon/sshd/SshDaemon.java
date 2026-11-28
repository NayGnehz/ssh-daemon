package com.sshdaemon.sshd;

import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static com.sshdaemon.sshd.SshFingerprint.fingerprintMD5;
import static com.sshdaemon.sshd.SshFingerprint.fingerprintSHA256;
import static org.apache.sshd.common.cipher.BuiltinCiphers.aes128ctr;
import static org.apache.sshd.common.cipher.BuiltinCiphers.aes128gcm;
import static org.apache.sshd.common.cipher.BuiltinCiphers.aes192ctr;
import static org.apache.sshd.common.cipher.BuiltinCiphers.aes256ctr;
import static org.apache.sshd.common.cipher.BuiltinCiphers.aes256gcm;
import static org.bouncycastle.jce.provider.BouncyCastleProvider.PROVIDER_NAME;
import static java.lang.Math.max;
import static java.util.Objects.isNull;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.service.quicksettings.TileService;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.sshdaemon.MainActivity;
import com.sshdaemon.R;
import com.sshdaemon.settings.SshDaemonPreferences;

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.common.session.SessionContext;
import org.apache.sshd.common.util.threads.ThreadUtils;
import org.apache.sshd.server.ServerBuilder;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.auth.password.UserAuthPasswordFactory;
import org.apache.sshd.server.auth.pubkey.RejectAllPublickeyAuthenticator;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;

public class SshDaemon extends Service {

    public static final String ACTION_SERVICE_STATE_CHANGED = "com.daemon.ssh.SERVICE_STATE_CHANGED";
    public static final String EXTRA_START_ERROR = "com.daemon.ssh.START_ERROR";
    public static final int NOTIFICATION_ID = 1;
    public static final String CHANNEL_ID = "SshDaemonServiceChannel";
    public static final String SSH_DAEMON = "SshDaemon";
    private static final Logger logger = LoggerFactory.getLogger(SshDaemon.class);
    private static final int THREAD_POOL_SIZE = 10;

    private static volatile boolean isServiceRunning = false;
    private static volatile String listeningInterface;

    // Loading this class for isRunning() does not initialize SSH cryptography.
    private static final class CryptoProvider {
        static {
            try {
                var previous = Security.getProvider(PROVIDER_NAME);
                if (!(previous instanceof BouncyCastleProvider)) {
                    // Probe the bundled provider before replacing Android's provider of the same name.
                    var bundled = new BouncyCastleProvider();
                    KeyPairGenerator.getInstance("EC", bundled);
                    Signature.getInstance("SHA256withECDSA", bundled);
                    Cipher.getInstance("AES/CTR/NoPadding", bundled);
                    for (var curve : List.of("secp256r1", "secp384r1", "secp521r1")) {
                        var parameters = AlgorithmParameters.getInstance("EC", bundled);
                        parameters.init(new ECGenParameterSpec(curve));
                        parameters.getParameterSpec(ECParameterSpec.class);
                    }
                    if (previous != null) {
                        Security.removeProvider(PROVIDER_NAME);
                    }
                    try {
                        if (Security.addProvider(bundled) < 0) {
                            throw new IllegalStateException("Could not register the bundled security provider");
                        }
                    } finally {
                        if (previous != null && Security.getProvider(PROVIDER_NAME) == null) {
                            Security.addProvider(previous);
                        }
                    }
                }
            } catch (GeneralSecurityException | RuntimeException | LinkageError e) {
                // Allow SSHD to use the platform's normal JCA providers if bundled BC cannot load.
                System.setProperty("org.apache.sshd.registerBouncyCastle", "false");
                logger.warn("Using platform cryptography for SSH", e);
            }
        }

        static void initialize() {
            // The nested class initializer registers the provider on first use.
        }
    }

    private static SimpleGeneratorHostKeyProvider appHostKeyProvider;

    private SshServer sshd;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    public SshDaemon() {
        // Default constructor required for Service
    }

    SshDaemon(String selectedInterface, int port, String user, String password, String sftpRootPath,
              SimpleGeneratorHostKeyProvider keyProvider) {
        init(selectedInterface, port, user, password, sftpRootPath, keyProvider);
    }

    private static synchronized SimpleGeneratorHostKeyProvider getAppHostKeyProvider(Context context) {
        if (appHostKeyProvider == null) {
            // SSHD initializes KeyPairProvider and all of its EC curve parameters
            // as soon as the concrete host-key provider is instantiated.
            CryptoProvider.initialize();
            var directory = context.getNoBackupFilesDir();
            if (directory == null || !directory.isDirectory()) {
                throw new IllegalStateException("App-private storage is unavailable");
            }
            var keyPath = directory.toPath().resolve("ssh_host_rsa_key");
            appHostKeyProvider = new PersistentHostKeyProvider(keyPath);
        }
        return appHostKeyProvider;
    }

    static final class PersistentHostKeyProvider extends SimpleGeneratorHostKeyProvider {
        PersistentHostKeyProvider(Path path) {
            super(path);
            setKeySize(256);
            setOverwriteAllowed(false);
        }

        @Override
        protected Iterable<KeyPair> resolveKeyPairs(SessionContext session, Path path)
                throws IOException, GeneralSecurityException {
            if (!Files.notExists(path)) {
                // Keep an existing identity regardless of its algorithm. An unreadable key
                // must not be silently replaced with a new identity.
                return readKeyPairs(session, path);
            }
            var generated = super.resolveKeyPairs(session, path);
            if (!Files.isRegularFile(path)) {
                throw new IOException("Could not persist the SSH host key");
            }
            return generated;
        }
    }

    public static boolean isRunning() {
        return isServiceRunning;
    }

    @Nullable
    public static String getListeningInterface() {
        return listeningInterface;
    }

    public static boolean needsLocalNetworkPermission(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                && context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED;
    }

    public static Map<SshFingerprint.DIGESTS, String> getFingerPrints(Context context) {
        try {
            return getFingerPrints(getAppHostKeyProvider(context));
        } catch (RuntimeException | LinkageError e) {
            logger.error("Could not load the host key fingerprint", e);
            return Collections.emptyMap();
        }
    }

    static Map<SshFingerprint.DIGESTS, String> getFingerPrints(SimpleGeneratorHostKeyProvider keyProvider) {
        var result = new HashMap<SshFingerprint.DIGESTS, String>();
        try {
            CryptoProvider.initialize();
            var keyPairs = keyProvider.loadKeys(null);
            if (!keyPairs.isEmpty()) {
                var publicKey = keyPairs.get(0).getPublic();
                result.put(SshFingerprint.DIGESTS.SHA256, fingerprintSHA256(publicKey));
                result.put(SshFingerprint.DIGESTS.MD5, fingerprintMD5(publicKey));
            } else {
                logger.warn("No host key pairs available");
            }
        } catch (Exception e) {
            logger.error("Failed to get fingerprints", e);
        }
        return result;
    }

    private void init(String selectedInterface, int port, String user, String password, String sftpRootPath,
                      SimpleGeneratorHostKeyProvider keyProvider) {

        if (port < 1024 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 1024 and 65535");
        }
        var sftpRoot = new File(sftpRootPath);
        if (!sftpRoot.exists() || !sftpRoot.canWrite()) {
            throw new IllegalArgumentException("SFTP root path does not exist or is not writable");
        }

        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("A non-empty password is required");
        }

        CryptoProvider.initialize();
        System.setProperty("user.home", sftpRootPath);

        this.sshd = ServerBuilder
                .builder()
                .publickeyAuthenticator(RejectAllPublickeyAuthenticator.INSTANCE)
                .cipherFactories(List.of(aes128ctr, aes192ctr, aes256ctr, aes128gcm, aes256gcm))
                .build();

        if (!isNull(selectedInterface)) {
            sshd.setHost(selectedInterface);
        }

        sshd.setPort(port);

        // Advertise only password authentication.
        sshd.setPasswordAuthenticator(new SshPasswordAuthenticator(user, password));
        sshd.setUserAuthFactories(List.of(UserAuthPasswordFactory.INSTANCE));
        sshd.setKeyPairProvider(keyProvider);

        // Always use native shell - this is the only supported shell
        logger.info("Using native system shell");
        sshd.setShellFactory(new NativeShellFactory(sftpRootPath));

        // Add command factory to support rsync and other command execution
        sshd.setCommandFactory(new NativeCommandFactory(sftpRootPath));

        int threadPools = max(THREAD_POOL_SIZE, Runtime.getRuntime().availableProcessors() * 2);
        logger.info("Thread pool size: {}", threadPools);
        SftpSubsystemFactory factory = new SftpSubsystemFactory.Builder()
                .withExecutorServiceProvider(() ->
                        ThreadUtils.newFixedThreadPool("SFTP-Subsystem", threadPools))
                .build();
        sshd.setSubsystemFactories(Collections.singletonList(factory));
        sshd.setFileSystemFactory(new VirtualFileSystemFactory(Paths.get(sftpRootPath)));
    }

    private Notification createNotification(String contentText, PendingIntent pendingIntent) {
        return new NotificationCompat.Builder(getApplicationContext(), CHANNEL_ID)
                .setContentTitle(SSH_DAEMON)
                .setContentText(contentText)
                .setSmallIcon(R.drawable.play_arrow_fill0_wght400_grad0_opsz48)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .build();
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {

        // The intent is only a trigger; all configuration is read from the
        // persisted preferences below. When the OS recreates a START_STICKY
        // service after the process was killed it re-delivers a null intent,
        // which is why we must not rely on any intent extras here.

        if (isServiceRunning) {
            return START_STICKY;
        }

        PendingIntent pendingIntent;
        int port;
        try {
            var notificationIntent = new Intent(this, MainActivity.class);
            pendingIntent = PendingIntent.getActivity(this,
                    0, notificationIntent, FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            var serviceChannel = new NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_ID,
                    NotificationManager.IMPORTANCE_HIGH
            );

            var manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(serviceChannel);

            var notification = createNotification(SSH_DAEMON, pendingIntent);
            startForeground(NOTIFICATION_ID, notification);

            if (needsLocalNetworkPermission(this)) {
                throw new SecurityException(getString(R.string.local_network_permission_title));
            }
            var preferences = SshDaemonPreferences.open(this);
            port = getConfiguredPort(preferences);
            var keyProvider = getAppHostKeyProvider(this);
            init(preferences.getNetworkInterface(), port, preferences.getUser(),
                    preferences.getPassword(), preferences.getSftpRootPath(), keyProvider);
            if (!keyProvider.loadKeys(null).iterator().hasNext()) {
                throw new IOException(getString(R.string.fingerprint_unavailable));
            }
            sshd.start();
        } catch (IOException | RuntimeException | LinkageError e) {
            logger.error("Failed to start SSH daemon", e);
            var detail = e.getLocalizedMessage();
            if (e instanceof LinkageError) {
                Throwable cause = e;
                for (int depth = 0; depth < 8 && cause.getCause() != null; depth++) {
                    cause = cause.getCause();
                }
                var causeDetail = cause.getLocalizedMessage();
                var description = causeDetail == null || causeDetail.trim().isEmpty()
                        ? cause.getClass().getSimpleName() : causeDetail;
                detail = getString(R.string.ssh_runtime_unavailable) + " (" + description + ")";
            }
            publishServiceState(detail == null || detail.trim().isEmpty() ? e.getClass().getSimpleName() : detail);
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }

        listeningInterface = sshd.getHost();
        isServiceRunning = true;
        publishServiceState(null);
        try {
            acquireLocks();
        } catch (RuntimeException e) {
            logger.warn("Could not acquire the server's wake or Wi-Fi lock", e);
        }
        try {
            updateNotification("SSH Server Running on port " + port, pendingIntent);
        } catch (RuntimeException e) {
            logger.warn("Could not update the server notification", e);
        }
        logger.info("SSH daemon started on port {}", port);
        return START_STICKY;
    }

    private void publishServiceState(@Nullable String error) {
        var update = new Intent(ACTION_SERVICE_STATE_CHANGED).setPackage(getPackageName());
        if (error != null) {
            update.putExtra(EXTRA_START_ERROR, error);
        }
        sendBroadcast(update);
        try {
            TileService.requestListeningState(this, new ComponentName(this, SshDaemonTileService.class));
        } catch (RuntimeException e) {
            logger.warn("Could not refresh the quick settings tile", e);
        }
    }

    private static int getConfiguredPort(SshDaemonPreferences preferences) {
        try {
            return Integer.parseInt(preferences.getPort());
        } catch (NumberFormatException e) {
            return Integer.parseInt(SshDaemonPreferences.DEFAULT_PORT);
        }
    }

    private void updateNotification(String status, PendingIntent pendingIntent) {
        Notification notification = createNotification(status, pendingIntent);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.notify(NOTIFICATION_ID, notification);
    }

    private void acquireLocks() {
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SshDaemon:WakeLock");
        if (!isNull(wakeLock)) {
            wakeLock.acquire(Long.MAX_VALUE);
        }

        // Use HIGH_PERF rather than LOW_LATENCY: for an SSH/SFTP server throughput
        // matters more than latency, and LOW_LATENCY caps aggregation/rate on some
        // Wi-Fi chipsets (e.g. Pixel 10), degrading transfer performance.
        WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (!isNull(wifiManager)) {
            wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SshDaemon:WifiLock");
        }
        if (!isNull(wifiLock)) {
            wifiLock.acquire();
        }
    }

    private void releaseLocks() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        if (wifiLock != null && wifiLock.isHeld()) {
            wifiLock.release();
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isServiceRunning = false;
        listeningInterface = null;
        releaseLocks();
        publishServiceState(null);
        try {
            if (sshd != null && sshd.isStarted()) {
                sshd.stop();
                logger.info("SSH daemon stopped");
            }
        } catch (IOException e) {
            logger.error("Failed to stop SSH daemon", e);
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(NOTIFICATION_ID);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        stopForeground(STOP_FOREGROUND_REMOVE);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.cancel(NOTIFICATION_ID);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
