package com.sshdaemon;

import static android.text.TextUtils.TruncateAt.END;
import static com.sshdaemon.sshd.SshDaemon.ACTION_SERVICE_STATE_CHANGED;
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
    private final BroadcastReceiver serviceStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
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
        updateActionButton(enable);
        updateServerStatusDisplay(enable);
    }

    private void setupBasicViewStates(boolean enable) {
        views.networkInterfaceSpinner.setEnabled(enable);
        views.portValue.setEnabled(enable);
        views.userValue.setEnabled(enable);
        views.passwordValue.setEnabled(enable);
        views.sftpPaths.setEnabled(enable);
        views.keepScreenOn.setEnabled(enable);
    }

    private void updateActionButton(boolean enable) {
        int iconResource = enable ? R.drawable.play_arrow_black_24dp : R.drawable.pause_black_24dp;
        views.startStopAction.setImageResource(iconResource);
    }

    // Server Status Management
    private void updateServerStatusDisplay(boolean enable) {
        if (!enable) {
            String statusText = getServerStatusText();
            views.serverStatusSummary.setText(statusText);
            views.serverStatusCard.setVisibility(View.VISIBLE);
        } else {
            views.serverStatusCard.setVisibility(View.GONE);
        }
    }

    private String getServerStatusText() {
        if (selectedInterface == null) {
            return buildAllInterfacesStatusText();
        } else {
            return "Server active on: " + selectedInterface;
        }
    }

    private String buildAllInterfacesStatusText() {
        var activeInterfaces = getActiveNetworkInterfaces();
        if (activeInterfaces.isEmpty()) {
            return "Server active on all available interfaces";
        } else {
            int count = activeInterfaces.size();
            String interfaceList = String.join(", ", activeInterfaces);
            String plural = count > 1 ? "s" : "";
            return "Server active on: " + interfaceList + " (" + count + " interface" + plural + ")";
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
        addFingerprintEntries(fingerPrints);
    }

    private void addFingerprintHeader() {
        var headerText = createFingerprintHeaderTextView();
        var layoutParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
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
        textView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
        ));
        textView.setTypeface(null, Typeface.BOLD);
        return textView;
    }

    private void addFingerprintEntries(Map<SshFingerprint.DIGESTS, String> fingerPrints) {
        var layoutParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
        );

        for (Map.Entry<SshFingerprint.DIGESTS, String> entry : fingerPrints.entrySet()) {
            var textView = createTextView(this, "(" + entry.getKey() + ") " + entry.getValue());
            views.serverFingerprints.addView(textView, layoutParams);
        }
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
        setSelectedInterface(preferences.getNetworkInterface());
        var adapter = (ArrayAdapter<String>) views.networkInterfaceSpinner.getAdapter();
        if (adapter == null) {
            return;
        }
        var position = adapter.getPosition(selectedInterface);

        if (position >= 0) {
            views.networkInterfaceSpinner.setSelection(position);
        }
    }

    private void restoreTextFields() {
        var defaultPort = getString(R.string.default_port_value);
        var defaultUser = getString(R.string.default_user_value);

        views.portValue.setText(preferences.getPort(defaultPort));
        views.userValue.setText(preferences.getUser(defaultUser));
        views.passwordValue.setText(preferences.getPassword());
    }

    private void restoreSftpPath() {
        var locations = getAllStorageLocations(this);
        var adapter = new ArrayAdapter<>(this, R.layout.spinner_item, locations);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item);
        views.sftpPaths.setAdapter(adapter);
        views.sftpPaths.setVisibility(locations.size() > 1 ? View.VISIBLE : View.GONE);
        var savedPath = preferences.getSftpRootPath();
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
        // ACCESS_LOCAL_NETWORK is only required (and only exists) when targeting
        // Android 17 (SDK 37 / CINNAMON_BUN) or higher. On lower target SDKs local
        // network access is implicitly granted via the INTERNET permission.
        //
        // During the Local Network Protections rollout this permission is NOT a
        // standard "dangerous" runtime permission, so requestPermissions() does not
        // show a dialog. The user must grant it from the app's settings screen, so
        // show a rationale first explaining why, then route them there on confirm.
        //
        // Called once the preceding permission steps are complete.
        if (!needsLocalNetworkPermission()) {
            return;
        }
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

    private boolean needsLocalNetworkPermission() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                && checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED;
    }

    // Service Status Management
    private boolean isStarted() {
        return SshDaemon.isRunning();
    }

    private void updateViews() {
        enableViews(!isStarted());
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
    private String getValue(EditText editText) {
        return editText.getText().toString().isEmpty() ?
                editText.getHint().toString() :
                editText.getText().toString();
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
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root_layout), (view, insets) -> {
            var systemBarsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(systemBarsInsets.left, systemBarsInsets.top,
                    systemBarsInsets.right, systemBarsInsets.bottom);
            return insets;
        });
    }

    private void initializeApp() {
        addFingerprintHeader();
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
        restoreValues();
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

    // Click Handlers
    public void startStopClicked(View view) {
        if (isStarted()) {
            handleStopService();
        } else {
            handleStartService();
        }
    }

    private void handleStopService() {
        enableViews(true);
        stopService();
    }

    private void handleStartService() {
        var serviceParams = collectServiceParameters();
        if (serviceParams.password.isEmpty()) {
            views.passwordLayout.setError(getString(R.string.password_required));
            views.passwordValue.requestFocus();
            return;
        }

        views.passwordLayout.setError(null);
        storeValues(serviceParams);
        enableViews(false);

        startSshDaemon();
    }

    private ServiceParameters collectServiceParameters() {
        var port = getValue(views.portValue);
        var user = getValue(views.userValue);
        var password = views.passwordValue.getText().toString();
        var sftpRootPath = views.sftpPaths.getSelectedItem().toString();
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
