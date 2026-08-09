package com.sshdaemon.settings;

import static com.sshdaemon.settings.PasswordGenerationPolicy.shouldGeneratePassword;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PasswordGenerationPolicyTest {

    @Test
    @DisplayName("Should generate once when a stopped server opens with automatic passwords enabled")
    void generatesForStoppedServerWhenEnabled() {
        assertTrue(shouldGeneratePassword(false, true));
    }

    @Test
    @DisplayName("Should restore the fixed password when automatic passwords are disabled")
    void restoresFixedPasswordWhenDisabled() {
        assertFalse(shouldGeneratePassword(false, false));
    }

    @Test
    @DisplayName("Should preserve the active server password regardless of the automatic setting")
    void preservesPasswordWhileServerRuns() {
        assertFalse(shouldGeneratePassword(true, true));
        assertFalse(shouldGeneratePassword(true, false));
    }
}
