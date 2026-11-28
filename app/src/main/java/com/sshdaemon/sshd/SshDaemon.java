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

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.service.quicksettings.TileService;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.sshdaemon.MainActivity;
import com.sshdaemon.R;
import com.sshdaemon.settings.SshDaemonPreferences;

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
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
import java.nio.file.Paths;
import java.security.Security;
import java.security.interfaces.ECPublicKey;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SshDaemon extends Service {

    public static final String ACTION_SERVICE_STATE_CHANGED = "com.daemon.ssh.SERVICE_STATE_CHANGED";
    public static final int NOTIFICATION_ID = 1;
    public static final String CHANNEL_ID = "SshDaemonServiceChannel";
    public static final String SSH_DAEMON = "SshDaemon";
    private static final Logger logger = LoggerFactory.getLogger(SshDaemon.class);
    private static final int THREAD_POOL_SIZE = 10;

    private static volatile boolean isServiceRunning = false;

    // Loading this class for isRunning() does not initialize SSH cryptography.
    private static final class CryptoProvider {
        static {
            var provider = Security.getProvider(PROVIDER_NAME);
            if (!(provider instanceof BouncyCastleProvider)) {
                // Android may supply an older provider under the same name.
                if (provider != null) {
                    Security.removeProvider(PROVIDER_NAME);
                }
                Security.addProvider(new BouncyCastleProvider());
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
            var directory = context.getNoBackupFilesDir();
            if (directory == null || !directory.isDirectory()) {
                throw new IllegalStateException("App-private storage is unavailable");
            }
            var keyPath = directory.toPath().resolve("ssh_host_rsa_key");
            appHostKeyProvider = new SimpleGeneratorHostKeyProvider(keyPath);
        }
        return appHostKeyProvider;
    }

    public static boolean isRunning() {
        return isServiceRunning;
    }

    public static Map<SshFingerprint.DIGESTS, String> getFingerPrints(Context context) {
        try {
            return getFingerPrints(getAppHostKeyProvider(context));
        } catch (IllegalStateException | LinkageError e) {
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
                ECPublicKey publicKey = (ECPublicKey) keyPairs.get(0).getPublic();
                result.put(SshFingerprint.DIGESTS.MD5, fingerprintMD5(publicKey));
                result.put(SshFingerprint.DIGESTS.SHA256, fingerprintSHA256(publicKey));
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

        var notificationIntent = new Intent(getApplicationContext(), MainActivity.class);
        var pendingIntent = PendingIntent.getActivity(getApplicationContext(),
                0, notificationIntent, FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        try {
            var serviceChannel = new NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_ID,
                    NotificationManager.IMPORTANCE_HIGH
            );

            var manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(serviceChannel);

            var notification = createNotification(SSH_DAEMON, pendingIntent);
            startForeground(NOTIFICATION_ID, notification);

            var preferences = SshDaemonPreferences.open(this);
            int port = getConfiguredPort(preferences);
            init(preferences.getNetworkInterface(), port, preferences.getUser(),
                    preferences.getPassword(), preferences.getSftpRootPath(), getAppHostKeyProvider(this));
            sshd.start();
            isServiceRunning = true;
            sendBroadcast(new Intent(ACTION_SERVICE_STATE_CHANGED).setPackage(getPackageName()));
            TileService.requestListeningState(this, new ComponentName(this, SshDaemonTileService.class));
            acquireLocks();
            logger.info("SSH daemon started on port {}", port);
            updateNotification("SSH Server Running on port " + port, pendingIntent);
        } catch (IOException e) {
            logger.error("Failed to start SSH daemon", e);
            updateNotification("Failed to start SSH Server: " + e.getMessage(), pendingIntent);
            stopSelf();
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.error("Invalid configuration", e);
            updateNotification("Invalid configuration: " + e.getMessage(), pendingIntent);
            stopSelf();
        }
        return START_STICKY;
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
        releaseLocks();
        sendBroadcast(new Intent(ACTION_SERVICE_STATE_CHANGED).setPackage(getPackageName()));
        TileService.requestListeningState(this, new ComponentName(this, SshDaemonTileService.class));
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
        manager.cancel(NOTIFICATION_ID);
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
