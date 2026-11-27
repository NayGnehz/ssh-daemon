package com.sshdaemon.settings;

import static com.sshdaemon.settings.SshDaemonPreferences.KEY_AUTO_RANDOM_PASSWORD_ENABLED;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_KEEP_SCREEN_ON;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_NETWORK_INTERFACE;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_PASSWORD;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_PASSWORD_AUTH_ENABLED;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_PORT;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_PUBLIC_KEY_AUTH_ENABLED;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_READ_ONLY;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_SFTP_ROOT_PATH;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_STABLE_KEYS_MIGRATED;
import static com.sshdaemon.settings.SshDaemonPreferences.KEY_USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.SharedPreferences;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

class SshDaemonPreferencesTest {

    private static final SshDaemonPreferences.LegacyKeys ENGLISH_KEYS = legacyKeys(
            "Network Interface", "8022", "user", "password", "Root path",
            "Password enabled", "read-only", "Keep screen on while running"
    );
    private static final SshDaemonPreferences.LegacyKeys CHINESE_KEYS = legacyKeys(
            "网络接口", "8022", "用户名", "密码", "Root 路径", "启用了密码", "只读", "运行时保持屏幕常亮"
    );

    private SharedPreferences preferences;
    private SharedPreferences.Editor editor;

    @BeforeEach
    void setUp() {
        preferences = mock(SharedPreferences.class);
        editor = mock(SharedPreferences.Editor.class);
        when(preferences.edit()).thenReturn(editor);
        when(editor.putString(anyString(), nullable(String.class))).thenReturn(editor);
        when(editor.putBoolean(anyString(), anyBoolean())).thenReturn(editor);
    }

    @Test
    void migrationUsesFirstMatchingLocaleAndPreservesEmptyPassword() {
        Map<String, Object> stored = new HashMap<>();
        stored.put("用户名", "current-user");
        stored.put("user", "stale-user");
        stored.put("密码", "");
        stored.put("8022", "2022");
        stored.put("Root 路径", "/storage/emulated/0");
        stored.put("启用了密码", false);
        stored.put("只读", true);

        Map<String, Object> updates = SshDaemonPreferences.migrationUpdates(
                stored,
                List.of(CHINESE_KEYS, ENGLISH_KEYS)
        );

        assertEquals("current-user", updates.get(KEY_USER));
        assertEquals("", updates.get(KEY_PASSWORD));
        assertEquals("2022", updates.get(KEY_PORT));
        assertEquals("/storage/emulated/0", updates.get(KEY_SFTP_ROOT_PATH));
        assertEquals(false, updates.get(KEY_PASSWORD_AUTH_ENABLED));
        assertEquals(true, updates.get(KEY_READ_ONLY));
        assertEquals(true, updates.get(KEY_STABLE_KEYS_MIGRATED));
    }

    @Test
    void migrationNeverOverwritesStableKeys() {
        Map<String, Object> stored = new HashMap<>();
        stored.put(KEY_USER, "stable-user");
        stored.put(KEY_PASSWORD, "stable-password");
        stored.put("用户名", "legacy-user");
        stored.put("密码", "legacy-password");

        Map<String, Object> updates = SshDaemonPreferences.migrationUpdates(
                stored,
                List.of(CHINESE_KEYS)
        );

        assertFalse(updates.containsKey(KEY_USER));
        assertFalse(updates.containsKey(KEY_PASSWORD));
        assertEquals(true, updates.get(KEY_STABLE_KEYS_MIGRATED));
    }

    @Test
    void migrationSkipsValuesWithUnexpectedTypes() {
        Map<String, Object> stored = new HashMap<>();
        stored.put("用户名", true);
        stored.put("启用了密码", "true");

        Map<String, Object> updates = SshDaemonPreferences.migrationUpdates(
                stored,
                List.of(CHINESE_KEYS)
        );

        assertFalse(updates.containsKey(KEY_USER));
        assertFalse(updates.containsKey(KEY_PASSWORD_AUTH_ENABLED));
        assertEquals(true, updates.get(KEY_STABLE_KEYS_MIGRATED));
    }

    @Test
    void completedMigrationDoesNothing() {
        Map<String, Object> stored = new HashMap<>();
        stored.put(KEY_STABLE_KEYS_MIGRATED, true);
        stored.put("用户名", "legacy-user");

        Map<String, Object> updates = SshDaemonPreferences.migrationUpdates(
                stored,
                List.of(CHINESE_KEYS)
        );

        assertTrue(updates.isEmpty());
    }

    @Test
    void completedMigrationStillImportsTheUpstreamKeepScreenOnSetting() {
        var stored = Map.of(KEY_STABLE_KEYS_MIGRATED, true,
                "Keep screen on while running", true, "user", "old-user");

        assertEquals(Map.of(KEY_KEEP_SCREEN_ON, true),
                SshDaemonPreferences.migrationUpdates(stored, List.of(CHINESE_KEYS, ENGLISH_KEYS)));
        assertTrue(SshDaemonPreferences.migrationUpdates(
                Map.of(KEY_STABLE_KEYS_MIGRATED, true, KEY_KEEP_SCREEN_ON, false,
                        "Keep screen on while running", true), List.of(ENGLISH_KEYS)).isEmpty());
    }

    @Test
    void migrationWritesStableValuesAndMarkerInOneEditorApply() {
        doReturn(Map.of(
                "网络接口", "wlan0",
                "密码", ""
        )).when(preferences).getAll();

        SshDaemonPreferences.migrateLegacyPreferences(preferences, List.of(CHINESE_KEYS));

        verify(editor).putString(KEY_NETWORK_INTERFACE, "wlan0");
        verify(editor).putString(KEY_PASSWORD, "");
        verify(editor).putBoolean(KEY_STABLE_KEYS_MIGRATED, true);
        verify(editor).apply();
    }

    @Test
    void completedMigrationDoesNotOpenAnEditor() {
        doReturn(Map.of(KEY_STABLE_KEYS_MIGRATED, true)).when(preferences).getAll();

        SshDaemonPreferences.migrateLegacyPreferences(preferences, List.of(CHINESE_KEYS));

        verify(preferences, never()).edit();
    }

    @Test
    void gettersHaveSafeDefaultsIncludingBothNewSwitchesEnabled() {
        when(preferences.getString(KEY_NETWORK_INTERFACE, null)).thenReturn(null);
        when(preferences.getString(KEY_PORT, SshDaemonPreferences.DEFAULT_PORT))
                .thenReturn(SshDaemonPreferences.DEFAULT_PORT);
        when(preferences.getString(KEY_USER, SshDaemonPreferences.DEFAULT_USER))
                .thenReturn(SshDaemonPreferences.DEFAULT_USER);
        when(preferences.getString(KEY_PASSWORD, "")).thenReturn("");
        when(preferences.getString(KEY_SFTP_ROOT_PATH, SshDaemonPreferences.DEFAULT_SFTP_ROOT_PATH))
                .thenReturn(SshDaemonPreferences.DEFAULT_SFTP_ROOT_PATH);
        when(preferences.getBoolean(KEY_PASSWORD_AUTH_ENABLED, true)).thenReturn(true);
        when(preferences.getBoolean(KEY_READ_ONLY, false)).thenReturn(false);
        when(preferences.getBoolean(KEY_KEEP_SCREEN_ON, false)).thenReturn(false);
        when(preferences.getBoolean(KEY_PUBLIC_KEY_AUTH_ENABLED, true)).thenReturn(true);
        when(preferences.getBoolean(KEY_AUTO_RANDOM_PASSWORD_ENABLED, true)).thenReturn(true);

        SshDaemonPreferences settings = new SshDaemonPreferences(preferences);

        assertNull(settings.getNetworkInterface());
        assertEquals("8022", settings.getPort());
        assertEquals("user", settings.getUser());
        assertEquals("", settings.getPassword());
        assertEquals("/", settings.getSftpRootPath());
        assertTrue(settings.isPasswordAuthenticationEnabled());
        assertFalse(settings.isReadOnly());
        assertFalse(settings.isKeepScreenOn());
        assertTrue(settings.isPublicKeyAuthenticationEnabled());
        assertTrue(settings.isAutoRandomPasswordEnabled());
    }

    @Test
    void emptyPasswordSetterStoresEmptyStringVerbatim() {
        SshDaemonPreferences settings = new SshDaemonPreferences(preferences);

        settings.setPassword("");

        verify(editor).putString(KEY_PASSWORD, "");
        verify(editor).apply();
    }

    @Test
    void fixedPasswordGetterReturnsTheSavedValueUnchanged() {
        when(preferences.getString(KEY_PASSWORD, "")).thenReturn("fixed-password");
        SshDaemonPreferences settings = new SshDaemonPreferences(preferences);

        assertEquals("fixed-password", settings.getPassword());
    }

    @Test
    void saveWritesEveryStablePreference() {
        SshDaemonPreferences settings = new SshDaemonPreferences(preferences);

        settings.save("wlan0", "2222", "alice", "", "/data",
                false, true, false, false, true);

        verify(editor).putString(KEY_NETWORK_INTERFACE, "wlan0");
        verify(editor).putString(KEY_PORT, "2222");
        verify(editor).putString(KEY_USER, "alice");
        verify(editor).putString(KEY_PASSWORD, "");
        verify(editor).putString(KEY_SFTP_ROOT_PATH, "/data");
        verify(editor).putBoolean(KEY_PASSWORD_AUTH_ENABLED, false);
        verify(editor).putBoolean(KEY_READ_ONLY, true);
        verify(editor).putBoolean(KEY_PUBLIC_KEY_AUTH_ENABLED, false);
        verify(editor).putBoolean(KEY_AUTO_RANDOM_PASSWORD_ENABLED, false);
        verify(editor).putBoolean(KEY_KEEP_SCREEN_ON, true);
        verify(editor).apply();
    }

    private static SshDaemonPreferences.LegacyKeys legacyKeys(String networkInterface,
                                                               String port,
                                                               String user,
                                                               String password,
                                                               String sftpRootPath,
                                                               String passwordAuth,
                                                               String readOnly,
                                                               String keepScreenOn) {
        return new SshDaemonPreferences.LegacyKeys(
                networkInterface,
                port,
                user,
                password,
                sftpRootPath,
                passwordAuth,
                readOnly,
                keepScreenOn
        );
    }
}
