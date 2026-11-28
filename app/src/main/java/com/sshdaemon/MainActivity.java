package com.sshdaemon;

import static android.text.TextUtils.TruncateAt.END;
import static com.sshdaemon.sshd.SshDaemon.ACTION_SERVICE_STATE_CHANGED;
import static com.sshdaemon.sshd.SshDaemon.EXTRA_START_ERROR;
import static com.sshdaemon.sshd.SshDaemon.NOTIFICATION_ID;
import static com.sshdaemon.sshd.SshDaemon.getFingerPrints;
import static com.sshdaemon.util.ExternalStorage.getAllStorageLocations;
import static com.sshdaemon.util.TextViewHelper.createTextView;
import static java.util.Objects.isNull;

import android.Manifest;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Process;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputLayout;
import com.sshdaemon.net.NetworkChangeReceiver;
import com.sshdaemon.settings.SshDaemonPreferences;
import com.sshdaemon.sshd.SshDaemon;
import com.sshdaemon.sshd.SshFingerprint;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private String selectedInterface;
    private boolean starting;
    private boolean startAfterLocalNetworkGrant;
    private String startError;
    private ViewHolder views;
    private SshDaemonPreferences preferences;
    private ConnectivityManager connectivityManager;
    private NetworkChangeReceiver networkChangeReceiver;
    private final ActivityResultLauncher<Intent> allFilesAccess = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> setupNotificationPermissions());
    private final ActivityResultLauncher<String> legacyStorageAccess = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> setupNotificationPermissions());
    private final ActivityResultLauncher<String> notificationAccess = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> setupLocalNetworkPermissions());
    private final ActivityResultLauncher<String> localNetworkAccess = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), this::onLocalNetworkPermissionResult);
    private final BroadcastReceiver serviceStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            starting = false;
            var error = intent.getStringExtra(EXTRA_START_ERROR);
            if (error != null || isStarted()) {
                startError = error;
            }
            updateViews();
        }
    };

    // ViewHolder pattern to cache view references
    private static class ViewHolder {
        final Spinner networkInterfaceSpinner;
        final EditText portValue;
        final EditText userValue;
        final EditText passwordValue;
        final Spinner sftpPaths;
        final SwitchMaterial keepScreenOn;
        final FloatingActionButton startStopAction;
        final androidx.cardview.widget.CardView serverStatusCard;
        final TextView serverStatusSummary;
        final LinearLayout serverFingerprints;
        final TextInputLayout passwordLayout;

        ViewHolder(MainActivity activity) {
            networkInterfaceSpinner = activity.findViewById(R.id.network_interface_spinner);
            portValue = activity.findViewById(R.id.port_value);
            userValue = activity.findViewById(R.id.user_value);
            passwordValue = activity.findViewById(R.id.password_value);
            sftpPaths = activity.findViewById(R.id.sftp_paths);
            keepScreenOn = activity.findViewById(R.id.keep_screen_on_switch);
            startStopAction = activity.findViewById(R.id.start_stop_action);
            serverStatusCard = activity.findViewById(R.id.server_status_card);
            serverStatusSummary = activity.findViewById(R.id.server_status_summary);
            serverFingerprints = activity.findViewById(R.id.server_fingerprints);
            passwordLayout = activity.findViewById(R.id.password_layout);
        }
    }

    // UI State Management
    private void enableViews(boolean enable) {
        setupBasicViewStates(enable);
        updateActionButton();
        updateServerStatusDisplay();
    }

    private void setupBasicViewStates(boolean enable) {
        views.networkInterfaceSpinner.setEnabled(enable);
        views.portValue.setEnabled(enable);
        views.userValue.setEnabled(enable);
        views.passwordValue.setEnabled(enable);
        views.sftpPaths.setEnabled(enable);
        views.keepScreenOn.setEnabled(enable);
    }

    private void updateActionButton() {
        int iconResource = isStarted() ? R.drawable.pause_black_24dp : R.drawable.play_arrow_black_24dp;
        views.startStopAction.setImageResource(iconResource);
        views.startStopAction.setEnabled(!starting);
    }

    // Server Status Management
    private void updateServerStatusDisplay() {
        if (!starting && !isStarted() && startError == null) {
            views.serverStatusCard.setVisibility(View.GONE);
            return;
        }
        String status = starting ? getString(R.string.server_starting)
                : isStarted() ? getServerStatusText() : getString(R.string.server_start_failed, startError);
        views.serverStatusSummary.setText(status);
        views.serverStatusCard.setVisibility(View.VISIBLE);
    }

    private String getServerStatusText() {
        var boundAddress = SshDaemon.getListeningInterface();
        if (boundAddress == null || boundAddress.isEmpty()) {
            return buildAllInterfacesStatusText();
        } else {
            return getString(R.string.server_active_on, boundAddress);
        }
    }

    private String buildAllInterfacesStatusText() {
        var activeInterfaces = getActiveNetworkInterfaces();
        if (activeInterfaces.isEmpty()) {
            return getString(R.string.server_active_on_all);
        } else {
            return getString(R.string.server_active_on, String.join(", ", activeInterfaces));
        }
    }

    private List<String> getActiveNetworkInterfaces() {
        var adapter = (ArrayAdapter<String>) views.networkInterfaceSpinner.getAdapter();
        List<String> activeInterfaces = new ArrayList<>();

        if (adapter != null && adapter.getCount() > 1) {
            // Skip the first item which is "all interfaces"
            for (int i = 1; i < adapter.getCount(); i++) {
                activeInterfaces.add(adapter.getItem(i));
            }
        }
        return activeInterfaces;
    }

    // Fingerprint Management
    private void setFingerPrints(Map<SshFingerprint.DIGESTS, String> fingerPrints) {
        views.serverFingerprints.removeAllViews();
        addFingerprintHeader();
        if (fingerPrints.isEmpty()) {
            addFingerprintLine(getString(R.string.fingerprint_unavailable));
        } else {
            for (var digest : SshFingerprint.DIGESTS.values()) {
                var value = fingerPrints.get(digest);
                if (value != null) {
                    addFingerprintLine(digest + ": " + value);
                }
            }
        }
    }

    private void addFingerprintHeader() {
        var headerText = createFingerprintHeaderTextView();
        var layoutParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        views.serverFingerprints.addView(headerText, layoutParams);
    }

    private TextView createFingerprintHeaderTextView() {
        var textView = new TextView(this);
        textView.setEllipsize(END);
        textView.setSingleLine();
        textView.setMaxLines(1);
        textView.setTextSize(11);
        textView.setText(R.string.fingerprints_label_text);
        textView.setTypeface(null, Typeface.BOLD);
        return textView;
    }

    private void addFingerprintLine(String text) {
        var textView = createTextView(this, text);
        textView.setSingleLine(false);
        textView.setEllipsize(null);
        views.serverFingerprints.addView(textView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    // Preferences Management
    private void storeValues(ServiceParameters serviceParameters) {
        preferences.save(
                selectedInterface,
                serviceParameters.port,
                serviceParameters.user,
                serviceParameters.password,
                serviceParameters.sftpRootPath,
                views.keepScreenOn.isChecked()
        );
    }

    private void restoreValues() {
        restoreNetworkInterface();
        restoreTextFields();
        views.keepScreenOn.setChecked(preferences.isKeepScreenOn());
        restoreSftpPath();
    }

    private void restoreNetworkInterface() {
        setSelectedInterface(isStarted() ? SshDaemon.getListeningInterface() : preferences.getNetworkInterface());
        var adapter = (ArrayAdapter<String>) views.networkInterfaceSpinner.getAdapter();
        if (adapter == null) {
            return;
        }
        var position = adapter.getPosition(selectedInterface);
        if (selectedInterface != null && position < 0) {
            adapter.add(selectedInterface);
            position = adapter.getCount() - 1;
        }
        views.networkInterfaceSpinner.setSelection(Math.max(position, 0));
    }

    private void restoreTextFields() {
        var defaultPort = getString(R.string.default_port_value);
        views.portValue.setText(preferences.getPort(defaultPort));
        var savedUser = preferences.getUser("");
        views.userValue.setText(savedUser.equals(getString(R.string.default_user_value))
                || savedUser.equals(SshDaemonPreferences.DEFAULT_USER) ? "" : savedUser);
        views.passwordValue.setText(preferences.getPassword());
    }

    private void restoreSftpPath() {
        var previous = views.sftpPaths.getSelectedItem();
        var locations = getAllStorageLocations(this);
        var adapter = new ArrayAdapter<>(this, R.layout.spinner_item, locations);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item);
        views.sftpPaths.setAdapter(adapter);
        views.sftpPaths.setVisibility(locations.size() > 1 ? View.VISIBLE : View.GONE);
        var savedPath = previous instanceof String path ? path : preferences.getSftpRootPath();
        var position = adapter.getPosition(savedPath);
        views.sftpPaths.setSelection(Math.max(position, 0));
    }

    // Permission Management
    private void setupStoragePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager() && openAllFilesAccessSettings()) {
                return;
            }
        } else if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            legacyStorageAccess.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            return;
        }
        setupNotificationPermissions();
    }

    private boolean openAllFilesAccessSettings() {
        var appSettings = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", getPackageName(), null));
        try {
            allFilesAccess.launch(appSettings);
            return true;
        } catch (ActivityNotFoundException noAppSettings) {
            try {
                allFilesAccess.launch(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                return true;
            } catch (ActivityNotFoundException noStorageSettings) {
                Log.w(SshDaemon.SSH_DAEMON, "All-files access settings are unavailable", noStorageSettings);
                return false;
            }
        }
    }

    private void setupNotificationPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationAccess.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            setupLocalNetworkPermissions();
        }
    }

    private void setupLocalNetworkPermissions() {
        if (SshDaemon.needsLocalNetworkPermission(this)) {
            localNetworkAccess.launch(Manifest.permission.ACCESS_LOCAL_NETWORK);
        }
    }

    private void onLocalNetworkPermissionResult(boolean granted) {
        if (!startAfterLocalNetworkGrant) {
            return;
        }
        startAfterLocalNetworkGrant = false;
        if (granted) {
            handleStartService();
        } else if (!shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK)) {
            showLocalNetworkSettings();
        }
    }

    private void showLocalNetworkSettings() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.local_network_permission_title)
                .setMessage(R.string.local_network_permission_message)
                .setPositiveButton(R.string.local_network_permission_open_settings,
                        (d, w) -> openLocalNetworkPermissionSettings())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void openLocalNetworkPermissionSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", getPackageName(), null));
        startActivity(intent);
    }

    // Service Status Management
    private boolean isStarted() {
        return SshDaemon.isRunning();
    }

    private void updateViews() {
        enableViews(!starting && !isStarted());
        applyKeepScreenOn();
    }

    /**
     * Keeps the screen awake while the SSH/SFTP server is running and the setting is
     * enabled. This prevents the device from locking mid-transfer, which on many
     * devices drops Wi-Fi into power-save mode and tanks throughput. The flag is a
     * window attribute (no permission required) and is cleared automatically once
     * the server stops or the toggle is turned off.
     */
    private void applyKeepScreenOn() {
        if (isStarted() && views.keepScreenOn.isChecked()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    // Utility Methods
    private String getValue(EditText editText, String fallback) {
        var value = editText.getText().toString();
        return value.isEmpty() ? fallback : value;
    }

    // Lifecycle Methods
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.main_activity);

        views = new ViewHolder(this);
        preferences = SshDaemonPreferences.open(this);
        setupNetworkChangeReceiver();
        setupWindowInsets();
        initializeApp();
        setupPasswordPersistence();
        views.keepScreenOn.setOnClickListener(view ->
                preferences.setKeepScreenOn(views.keepScreenOn.isChecked()));
        if (savedInstanceState == null) {
            setupStoragePermissions();
        }
    }

    private void setupNetworkChangeReceiver() {
        connectivityManager = getSystemService(ConnectivityManager.class);
        if (connectivityManager == null) {
            return;
        }
        var receiver = new NetworkChangeReceiver(views.networkInterfaceSpinner, connectivityManager, this);
        try {
            connectivityManager.registerDefaultNetworkCallback(receiver);
            networkChangeReceiver = receiver;
        } catch (RuntimeException e) {
            Log.w(SshDaemon.SSH_DAEMON, "Could not monitor the default network", e);
        }
    }

    private void setupWindowInsets() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_layout), (view, insets) -> {
            var systemBarsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(systemBarsInsets.left, systemBarsInsets.top,
                    systemBarsInsets.right, systemBarsInsets.bottom);
            return insets;
        });
    }

    private void initializeApp() {
        addFingerprintHeader();
        addFingerprintLine(getString(R.string.fingerprint_loading));
        restoreValues();
        updateViews();
        var appContext = getApplicationContext();
        new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            var fingerprints = getFingerPrints(appContext);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    setFingerPrints(fingerprints);
                }
            });
        }, "sshdaemon-fingerprints").start();
    }

    private void setupPasswordPersistence() {
        views.passwordValue.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                // No-op.
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                // No-op.
            }

            @Override
            public void afterTextChanged(Editable editable) {
                preferences.setPassword(editable.toString());
                views.passwordLayout.setError(null);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        ContextCompat.registerReceiver(this, serviceStateReceiver,
                new IntentFilter(ACTION_SERVICE_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        restoreSftpPath();
        updateViews();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(serviceStateReceiver);
    }

    @Override
    protected void onDestroy() {
        if (networkChangeReceiver != null) {
            connectivityManager.unregisterNetworkCallback(networkChangeReceiver);
        }
        super.onDestroy();
        var notificationManager = getSystemService(NotificationManager.class);
        if (!isNull(notificationManager)) {
            notificationManager.cancel(NOTIFICATION_ID);
        }
    }

    // Public Interface Methods
    public void setSelectedInterface(String selectedInterface) {
        this.selectedInterface = selectedInterface;
    }

    public String getSelectedInterface() {
        return isStarted() ? SshDaemon.getListeningInterface() : selectedInterface;
    }

    // Click Handlers
    public void startStopClicked(View view) {
        if (isStarted()) {
            handleStopService();
        } else {
            handleStartService();
        }
    }

    private void handleStopService() {
        stopService();
    }

    private void handleStartService() {
        var serviceParams = collectServiceParameters();
        if (serviceParams.password.isEmpty()) {
            views.passwordLayout.setError(getString(R.string.password_required));
            views.passwordValue.requestFocus();
            return;
        }
        if (serviceParams.sftpRootPath == null) {
            Toast.makeText(this, R.string.sftp_root_unavailable, Toast.LENGTH_LONG).show();
            return;
        }
        if (SshDaemon.needsLocalNetworkPermission(this)) {
            startAfterLocalNetworkGrant = true;
            setupLocalNetworkPermissions();
            return;
        }
        startError = null;
        views.passwordLayout.setError(null);
        var chosenInterface = views.networkInterfaceSpinner.getSelectedItem();
        if (chosenInterface instanceof String address) {
            selectedInterface = views.networkInterfaceSpinner.getSelectedItemPosition() > 0 ? address : null;
        }
        storeValues(serviceParams);
        starting = true;
        updateViews();
        try {
            startSshDaemon();
        } catch (RuntimeException e) {
            Log.w(SshDaemon.SSH_DAEMON, "Android refused to start the server", e);
            starting = false;
            startError = e.getLocalizedMessage();
            if (startError == null) {
                startError = e.getClass().getSimpleName();
            }
            updateViews();
        }
    }

    private ServiceParameters collectServiceParameters() {
        var port = getValue(views.portValue, SshDaemonPreferences.DEFAULT_PORT);
        var user = getValue(views.userValue, SshDaemonPreferences.DEFAULT_USER);
        var password = views.passwordValue.getText().toString();
        var path = views.sftpPaths.getSelectedItem();
        var sftpRootPath = path == null ? null : path.toString();
        return new ServiceParameters(port, user, password, sftpRootPath);
    }

    private record ServiceParameters(String port, String user, String password, String sftpRootPath) {
    }

    // Service Management
    private void startSshDaemon() {
        // Configuration is persisted via storeValues() before this call; the service
        // reads it from preferences, so the intent is only a start trigger.
        ContextCompat.startForegroundService(this, new Intent(this, SshDaemon.class));
    }

    public void stopService() {
        var sshDaemonIntent = new Intent(this, SshDaemon.class);
        stopService(sshDaemonIntent);
    }
}
