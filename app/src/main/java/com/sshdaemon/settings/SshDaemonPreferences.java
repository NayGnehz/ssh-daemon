package com.sshdaemon.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import com.sshdaemon.R;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Shared, locale-independent access to the SSH daemon preferences.
 *
 * <p>The original implementation used translated string values as preference keys. This class
 * keeps the existing preference file, migrates every supported translation once, and exposes
 * stable ASCII keys to the activity, quick-settings tile and service.</p>
 */
public final class SshDaemonPreferences {

    public static final String PREFERENCES_NAME = "com.sshdaemon.MainActivity";

    public static final String KEY_NETWORK_INTERFACE = "sshdaemon.network_interface";
    public static final String KEY_PORT = "sshdaemon.port";
    public static final String KEY_USER = "sshdaemon.user";
    public static final String KEY_PASSWORD = "sshdaemon.password";
    public static final String KEY_SFTP_ROOT_PATH = "sshdaemon.sftp_root_path";
    public static final String KEY_PASSWORD_AUTH_ENABLED = "sshdaemon.password_auth_enabled";
    public static final String KEY_READ_ONLY = "sshdaemon.read_only";
    public static final String KEY_KEEP_SCREEN_ON = "sshdaemon.keep_screen_on";
    public static final String KEY_PUBLIC_KEY_AUTH_ENABLED = "sshdaemon.public_key_auth_enabled";
    public static final String KEY_AUTO_RANDOM_PASSWORD_ENABLED =
            "sshdaemon.auto_random_password_enabled";

    static final String KEY_STABLE_KEYS_MIGRATED = "sshdaemon.stable_keys_migrated_v1";

    public static final String DEFAULT_PORT = "8022";
    public static final String DEFAULT_USER = "user";
    public static final String DEFAULT_SFTP_ROOT_PATH = "/";

    private static final List<Locale> LEGACY_LOCALES = List.of(
            Locale.ENGLISH,
            Locale.CHINESE,
            Locale.forLanguageTag("ru"),
            Locale.forLanguageTag("uk"),
            Locale.forLanguageTag("pt-BR")
    );

    private final SharedPreferences preferences;

    SshDaemonPreferences(SharedPreferences preferences) {
        this.preferences = Objects.requireNonNull(preferences);
    }

    /** Opens the activity's historical preference file and migrates legacy localized keys. */
    public static SshDaemonPreferences open(Context context) {
        Objects.requireNonNull(context);
        SharedPreferences preferences = context.getSharedPreferences(
                PREFERENCES_NAME,
                Context.MODE_PRIVATE
        );
        migrateLegacyPreferences(preferences, collectLegacyKeys(context));
        return new SshDaemonPreferences(preferences);
    }

    public String getNetworkInterface() {
        return preferences.getString(KEY_NETWORK_INTERFACE, null);
    }

    public String getPort() {
        return preferences.getString(KEY_PORT, DEFAULT_PORT);
    }

    public String getPort(String defaultValue) {
        return preferences.getString(KEY_PORT, Objects.requireNonNull(defaultValue));
    }

    public String getUser() {
        return preferences.getString(KEY_USER, DEFAULT_USER);
    }

    public String getUser(String defaultValue) {
        return preferences.getString(KEY_USER, Objects.requireNonNull(defaultValue));
    }

    /** Returns an empty string when no password has been saved; UI hint text is never a value. */
    public String getPassword() {
        return preferences.getString(KEY_PASSWORD, "");
    }

    public String getSftpRootPath() {
        return preferences.getString(KEY_SFTP_ROOT_PATH, DEFAULT_SFTP_ROOT_PATH);
    }

    public boolean isPasswordAuthenticationEnabled() {
        return preferences.getBoolean(KEY_PASSWORD_AUTH_ENABLED, true);
    }

    public boolean isReadOnly() {
        return preferences.getBoolean(KEY_READ_ONLY, false);
    }

    public boolean isKeepScreenOn() {
        return preferences.getBoolean(KEY_KEEP_SCREEN_ON, false);
    }

    public boolean isPublicKeyAuthenticationEnabled() {
        return preferences.getBoolean(KEY_PUBLIC_KEY_AUTH_ENABLED, true);
    }

    public boolean isAutoRandomPasswordEnabled() {
        return preferences.getBoolean(KEY_AUTO_RANDOM_PASSWORD_ENABLED, true);
    }

    public void setNetworkInterface(String networkInterface) {
        preferences.edit().putString(KEY_NETWORK_INTERFACE, networkInterface).apply();
    }

    public void setPort(String port) {
        preferences.edit().putString(KEY_PORT, Objects.requireNonNull(port)).apply();
    }

    public void setUser(String user) {
        preferences.edit().putString(KEY_USER, Objects.requireNonNull(user)).apply();
    }

    /** Saves the supplied password verbatim, including the empty string. */
    public void setPassword(String password) {
        preferences.edit().putString(KEY_PASSWORD, Objects.requireNonNull(password)).apply();
    }

    public void setSftpRootPath(String sftpRootPath) {
        preferences.edit().putString(KEY_SFTP_ROOT_PATH, Objects.requireNonNull(sftpRootPath)).apply();
    }

    public void setPasswordAuthenticationEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_PASSWORD_AUTH_ENABLED, enabled).apply();
    }

    public void setReadOnly(boolean readOnly) {
        preferences.edit().putBoolean(KEY_READ_ONLY, readOnly).apply();
    }

    public void setPublicKeyAuthenticationEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_PUBLIC_KEY_AUTH_ENABLED, enabled).apply();
    }

    public void setAutoRandomPasswordEnabled(boolean enabled) {
        preferences.edit().putBoolean(KEY_AUTO_RANDOM_PASSWORD_ENABLED, enabled).apply();
    }

    /** Atomically saves all values shown by the main activity. */
    public void save(String networkInterface,
                     String port,
                     String user,
                     String password,
                     String sftpRootPath,
                     boolean passwordAuthenticationEnabled,
                     boolean readOnly,
                     boolean publicKeyAuthenticationEnabled,
                     boolean autoRandomPasswordEnabled,
                     boolean keepScreenOn) {
        preferences.edit()
                .putString(KEY_NETWORK_INTERFACE, networkInterface)
                .putString(KEY_PORT, Objects.requireNonNull(port))
                .putString(KEY_USER, Objects.requireNonNull(user))
                .putString(KEY_PASSWORD, Objects.requireNonNull(password))
                .putString(KEY_SFTP_ROOT_PATH, Objects.requireNonNull(sftpRootPath))
                .putBoolean(KEY_PASSWORD_AUTH_ENABLED, passwordAuthenticationEnabled)
                .putBoolean(KEY_READ_ONLY, readOnly)
                .putBoolean(KEY_PUBLIC_KEY_AUTH_ENABLED, publicKeyAuthenticationEnabled)
                .putBoolean(KEY_AUTO_RANDOM_PASSWORD_ENABLED, autoRandomPasswordEnabled)
                .putBoolean(KEY_KEEP_SCREEN_ON, keepScreenOn)
                .apply();
    }

    private static List<LegacyKeys> collectLegacyKeys(Context context) {
        List<LegacyKeys> result = new ArrayList<>();
        Set<List<String>> seen = new LinkedHashSet<>();

        addLegacyKeys(result, seen, context);
        for (Locale locale : LEGACY_LOCALES) {
            Configuration configuration = new Configuration(context.getResources().getConfiguration());
            configuration.setLocale(locale);
            addLegacyKeys(result, seen, context.createConfigurationContext(configuration));
        }
        return result;
    }

    private static void addLegacyKeys(List<LegacyKeys> result,
                                      Set<List<String>> seen,
                                      Context localizedContext) {
        LegacyKeys keys = new LegacyKeys(
                localizedContext.getString(R.string.select_network_interface),
                localizedContext.getString(R.string.default_port_value),
                localizedContext.getString(R.string.default_user_value),
                localizedContext.getString(R.string.default_password_value),
                localizedContext.getString(R.string.sftp_root_path),
                localizedContext.getString(R.string.password_authentication_enabled),
                localizedContext.getString(R.string.read_only),
                localizedContext.getString(R.string.keep_screen_on)
        );
        if (seen.add(keys.asList())) {
            result.add(keys);
        }
    }

    static synchronized void migrateLegacyPreferences(SharedPreferences preferences,
                                                       List<LegacyKeys> legacyKeys) {
        Map<String, ?> stored = preferences.getAll();
        Map<String, Object> updates = migrationUpdates(stored, legacyKeys);
        if (updates.isEmpty()) {
            return;
        }

        SharedPreferences.Editor editor = preferences.edit();
        for (Map.Entry<String, Object> update : updates.entrySet()) {
            Object value = update.getValue();
            if (value instanceof String stringValue) {
                editor.putString(update.getKey(), stringValue);
            } else if (value instanceof Boolean booleanValue) {
                editor.putBoolean(update.getKey(), booleanValue);
            }
        }
        editor.apply();
    }

    static Map<String, Object> migrationUpdates(Map<String, ?> stored,
                                                List<LegacyKeys> legacyKeys) {
        Map<String, Object> updates = new LinkedHashMap<>();
        // Upstream introduced this setting after the fork's original migration.
        migrateBoolean(stored, updates, KEY_KEEP_SCREEN_ON,
                legacyKeys.stream().map(keys -> keys.keepScreenOn).collect(Collectors.toList()));
        if (Boolean.TRUE.equals(stored.get(KEY_STABLE_KEYS_MIGRATED))) {
            return updates;
        }

        migrateString(stored, updates, KEY_NETWORK_INTERFACE,
                legacyKeys.stream().map(keys -> keys.networkInterface).collect(Collectors.toList()));
        migrateString(stored, updates, KEY_PORT,
                legacyKeys.stream().map(keys -> keys.port).collect(Collectors.toList()));
        migrateString(stored, updates, KEY_USER,
                legacyKeys.stream().map(keys -> keys.user).collect(Collectors.toList()));
        migrateString(stored, updates, KEY_PASSWORD,
                legacyKeys.stream().map(keys -> keys.password).collect(Collectors.toList()));
        migrateString(stored, updates, KEY_SFTP_ROOT_PATH,
                legacyKeys.stream().map(keys -> keys.sftpRootPath).collect(Collectors.toList()));
        migrateBoolean(stored, updates, KEY_PASSWORD_AUTH_ENABLED,
                legacyKeys.stream().map(keys -> keys.passwordAuthenticationEnabled)
                        .collect(Collectors.toList()));
        migrateBoolean(stored, updates, KEY_READ_ONLY,
                legacyKeys.stream().map(keys -> keys.readOnly).collect(Collectors.toList()));
        updates.put(KEY_STABLE_KEYS_MIGRATED, true);
        return updates;
    }

    private static void migrateString(Map<String, ?> stored,
                                      Map<String, Object> updates,
                                      String stableKey,
                                      List<String> legacyKeys) {
        migrateValue(stored, updates, stableKey, legacyKeys, String.class);
    }

    private static void migrateBoolean(Map<String, ?> stored,
                                       Map<String, Object> updates,
                                       String stableKey,
                                       List<String> legacyKeys) {
        migrateValue(stored, updates, stableKey, legacyKeys, Boolean.class);
    }

    private static void migrateValue(Map<String, ?> stored,
                                     Map<String, Object> updates,
                                     String stableKey,
                                     List<String> legacyKeys,
                                     Class<?> valueType) {
        if (stored.containsKey(stableKey)) {
            return;
        }
        for (String legacyKey : legacyKeys) {
            Object value = stored.get(legacyKey);
            if (valueType.isInstance(value)) {
                updates.put(stableKey, value);
                return;
            }
        }
    }

    static final class LegacyKeys {
        private final String networkInterface;
        private final String port;
        private final String user;
        private final String password;
        private final String sftpRootPath;
        private final String passwordAuthenticationEnabled;
        private final String readOnly;
        private final String keepScreenOn;

        LegacyKeys(String networkInterface,
                   String port,
                   String user,
                   String password,
                   String sftpRootPath,
                   String passwordAuthenticationEnabled,
                   String readOnly,
                   String keepScreenOn) {
            this.networkInterface = networkInterface;
            this.port = port;
            this.user = user;
            this.password = password;
            this.sftpRootPath = sftpRootPath;
            this.passwordAuthenticationEnabled = passwordAuthenticationEnabled;
            this.readOnly = readOnly;
            this.keepScreenOn = keepScreenOn;
        }

        private List<String> asList() {
            return List.of(
                    networkInterface,
                    port,
                    user,
                    password,
                    sftpRootPath,
                    passwordAuthenticationEnabled,
                    readOnly,
                    keepScreenOn
            );
        }
    }
}
