package com.sshdaemon.settings;

/** Decides whether the activity may replace the saved password with a random value. */
public final class PasswordGenerationPolicy {

    private PasswordGenerationPolicy() {
    }

    public static boolean shouldGeneratePassword(boolean serviceRunning,
                                                 boolean autoRandomPasswordEnabled) {
        return autoRandomPasswordEnabled && !serviceRunning;
    }
}
