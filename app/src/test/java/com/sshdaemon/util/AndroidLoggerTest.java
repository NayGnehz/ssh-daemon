package com.sshdaemon.util;

import static org.mockito.Mockito.mockStatic;

import android.util.Log;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class AndroidLoggerTest {

    @Test
    void routesFormattedSlf4jWarningsAndExceptionsToLogcat() {
        var logger = LoggerFactory.getLogger("ssh.test");
        var failure = new IllegalStateException("test cause");

        try (var logcat = mockStatic(Log.class)) {
            logcat.when(() -> Log.isLoggable("SshDaemon", Log.WARN)).thenReturn(true);

            logger.warn("Transfer {} failed", "probe.txt", failure);

            logcat.verify(() -> Log.w("SshDaemon", "ssh.test: Transfer probe.txt failed", failure));
        }
    }
}
