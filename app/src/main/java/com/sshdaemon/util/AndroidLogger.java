package com.sshdaemon.util;

import android.util.Log;

import org.slf4j.ILoggerFactory;
import org.slf4j.IMarkerFactory;
import org.slf4j.Logger;
import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.BasicMDCAdapter;
import org.slf4j.helpers.BasicMarkerFactory;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;
import org.slf4j.spi.MDCAdapter;
import org.slf4j.spi.SLF4JServiceProvider;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Routes app and MINA SSHD logging through Android Logcat. */
public final class AndroidLogger implements SLF4JServiceProvider {

    private final Map<String, Logger> loggers = new ConcurrentHashMap<>();
    private final ILoggerFactory loggerFactory = name -> loggers.computeIfAbsent(name, LogcatLogger::new);
    private final IMarkerFactory markerFactory = new BasicMarkerFactory();
    private final MDCAdapter mdcAdapter = new BasicMDCAdapter();

    @Override
    public ILoggerFactory getLoggerFactory() {
        return loggerFactory;
    }

    @Override
    public IMarkerFactory getMarkerFactory() {
        return markerFactory;
    }

    @Override
    public MDCAdapter getMDCAdapter() {
        return mdcAdapter;
    }

    @Override
    public String getRequestedApiVersion() {
        return "2.0";
    }

    @Override
    public void initialize() {
        // Logcat needs no setup.
    }

    private static final class LogcatLogger extends LegacyAbstractLogger {
        private static final long serialVersionUID = 1L;
        private static final String TAG = "SshDaemon";

        LogcatLogger(String name) {
            this.name = name;
        }

        @Override
        public boolean isTraceEnabled() {
            return Log.isLoggable(TAG, Log.VERBOSE);
        }

        @Override
        public boolean isDebugEnabled() {
            return Log.isLoggable(TAG, Log.DEBUG);
        }

        @Override
        public boolean isInfoEnabled() {
            return Log.isLoggable(TAG, Log.INFO);
        }

        @Override
        public boolean isWarnEnabled() {
            return Log.isLoggable(TAG, Log.WARN);
        }

        @Override
        public boolean isErrorEnabled() {
            return Log.isLoggable(TAG, Log.ERROR);
        }

        @Override
        protected String getFullyQualifiedCallerName() {
            return LogcatLogger.class.getName();
        }

        @Override
        protected void handleNormalizedLoggingCall(Level level, Marker marker, String pattern,
                                                    Object[] arguments, Throwable throwable) {
            String message = name + ": " + MessageFormatter.basicArrayFormat(pattern, arguments);
            switch (level) {
                case TRACE -> Log.v(TAG, message, throwable);
                case DEBUG -> Log.d(TAG, message, throwable);
                case INFO -> Log.i(TAG, message, throwable);
                case WARN -> Log.w(TAG, message, throwable);
                case ERROR -> Log.e(TAG, message, throwable);
            }
        }
    }
}

