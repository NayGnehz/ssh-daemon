package com.sshdaemon.sshd;

import static com.sshdaemon.sshd.SshDaemon.ACTION_SERVICE_STATE_CHANGED;
import static com.sshdaemon.sshd.SshDaemon.INTERFACE;
import static com.sshdaemon.sshd.SshDaemon.PASSWORD;
import static com.sshdaemon.sshd.SshDaemon.PASSWORD_AUTH_ENABLED;
import static com.sshdaemon.sshd.SshDaemon.PORT;
import static com.sshdaemon.sshd.SshDaemon.PUBLIC_KEY_AUTH_ENABLED;
import static com.sshdaemon.sshd.SshDaemon.READ_ONLY;
import static com.sshdaemon.sshd.SshDaemon.SFTP_ROOT_PATH;
import static com.sshdaemon.sshd.SshDaemon.USER;
import static com.sshdaemon.util.ExternalStorage.createDirIfNotExists;
import static com.sshdaemon.util.ExternalStorage.getRootPath;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.sshdaemon.MainActivity;
import com.sshdaemon.R;
import com.sshdaemon.settings.SshDaemonPreferences;

public class SshDaemonTileService extends TileService {

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            syncTileState();
        }
    };

    @Override
    public void onStartListening() {
        super.onStartListening();
        ContextCompat.registerReceiver(this, stateReceiver,
                new IntentFilter(ACTION_SERVICE_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        syncTileState();
    }

    @Override
    public void onStopListening() {
        super.onStopListening();
        unregisterReceiver(stateReceiver);
    }

    @Override
    public void onClick() {
        super.onClick();
        if (SshDaemon.isRunning()) {
            stopSshDaemon();
        } else {
            startSshDaemon();
        }
    }

    private void syncTileState() {
        Tile tile = getQsTile();
        if (tile == null) return;
        if (SshDaemon.isRunning()) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setLabel(getString(R.string.app_name));
            tile.setIcon(Icon.createWithResource(this, R.drawable.pause_black_24dp));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle(getString(R.string.server_status_running));
            }
        } else {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setLabel(getString(R.string.app_name));
            tile.setIcon(Icon.createWithResource(this, R.drawable.play_arrow_black_24dp));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle(getString(R.string.server_status_stopped));
            }
        }
        tile.updateTile();
    }

    private void startSshDaemon() {
        SshDaemonPreferences preferences = SshDaemonPreferences.open(this);
        boolean passwordAuthEnabled = preferences.isPasswordAuthenticationEnabled();
        boolean publicKeyAuthEnabled = preferences.isPublicKeyAuthenticationEnabled();
        if (publicKeyAuthEnabled
                && !createDirIfNotExists(getRootPath() + SshDaemon.SSH_DAEMON)) {
            Toast.makeText(
                    this,
                    R.string.public_key_directory_creation_failed,
                    Toast.LENGTH_LONG
            ).show();
            openMainActivity();
            return;
        }
        boolean authorizedKeysLoaded = publicKeyAuthEnabled
                && SshDaemon.publicKeyAuthenticationExists();
        String password = preferences.getPassword();
        AuthenticationPolicy authenticationPolicy = AuthenticationPolicy.resolve(
                publicKeyAuthEnabled,
                authorizedKeysLoaded,
                passwordAuthEnabled
        );

        if (authenticationPolicy.isPasswordAuthenticationEnabled()
                && !authenticationPolicy.isPasswordUsable(password)) {
            openMainActivity();
            return;
        }

        String selectedInterface = preferences.getNetworkInterface();
        String portStr = preferences.getPort(getString(R.string.default_port_value));
        String user = preferences.getUser(getString(R.string.default_user_value));
        String sftpRootPath = preferences.getSftpRootPath();
        boolean readOnly = preferences.isReadOnly();

        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            port = 8022;
        }

        Intent intent = new Intent(this, SshDaemon.class);
        intent.putExtra(INTERFACE, selectedInterface);
        intent.putExtra(PORT, port);
        intent.putExtra(USER, user);
        intent.putExtra(PASSWORD, password != null ? password : "");
        intent.putExtra(SFTP_ROOT_PATH, sftpRootPath);
        intent.putExtra(PASSWORD_AUTH_ENABLED, passwordAuthEnabled);
        intent.putExtra(PUBLIC_KEY_AUTH_ENABLED, publicKeyAuthEnabled);
        intent.putExtra(READ_ONLY, readOnly);

        ContextCompat.startForegroundService(this, intent);
    }

    private void openMainActivity() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(
                    this, 0, intent, PendingIntent.FLAG_IMMUTABLE));
        } else {
            //noinspection StartActivityAndCollapseDeprecated
            startActivityAndCollapse(intent);
        }
    }

    private void stopSshDaemon() {
        stopService(new Intent(this, SshDaemon.class));
    }
}
