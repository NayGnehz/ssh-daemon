package com.sshdaemon.sshd;

import static com.sshdaemon.sshd.SshDaemon.getFingerPrints;
import static com.sshdaemon.sshd.SshDaemon.isRunning;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;

import org.apache.sshd.client.SshClient;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.auth.password.UserAuthPasswordFactory;
import org.apache.sshd.server.auth.pubkey.RejectAllPublickeyAuthenticator;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.client.SftpClient;
import org.apache.sshd.sftp.client.SftpClientFactory;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

class SshDaemonTest {

    @TempDir
    Path hostKeyDirectory;
    private SimpleGeneratorHostKeyProvider hostKeyProvider;

    @BeforeEach
    void setUp() {
        hostKeyProvider = new SimpleGeneratorHostKeyProvider(hostKeyDirectory.resolve("host-key"));
        // Reset the static isServiceRunning flag before each test
        resetServiceRunningFlag();
    }

    @Test
    void reportsAndroidStartupDenialAndStopsWithoutRestarting() {
        var service = mock(SshDaemon.class, CALLS_REAL_METHODS);
        doReturn("com.daemon.ssh").when(service).getPackageName();
        doThrow(new SecurityException("Foreground launch denied"))
                .when(service).getSystemService(NotificationManager.class);

        try (var intents = mockConstruction(Intent.class, (intent, constructor) -> {
            if (constructor.arguments().equals(List.of(SshDaemon.ACTION_SERVICE_STATE_CHANGED))) {
                when(intent.setPackage("com.daemon.ssh")).thenReturn(intent);
            }
        })) {
            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 17));

            var error = intents.constructed().get(1);
            verify(error).putExtra(SshDaemon.EXTRA_START_ERROR, "Foreground launch denied");
            verify(service).sendBroadcast(error);
            verify(service).stopSelfResult(17);
            assertFalse(isRunning());
        }
    }

    @Nested
    @DisplayName("Service Status Tests")
    class ServiceStatusTests {

        @Test
        @DisplayName("Should return false when service is not running initially")
        void testIsRunningInitiallyFalse() {
            assertFalse(isRunning(), "Service should not be running initially");
        }

        @Test
        @DisplayName("Should track service running state correctly")
        void testServiceRunningStateTracking() {
            // Initially false
            assertFalse(isRunning());

            // Set to true (simulating service start)
            setServiceRunningFlag(true);
            assertTrue(isRunning(), "Service should be running after start");

            // Set to false (simulating service stop)
            setServiceRunningFlag(false);
            assertFalse(isRunning(), "Service should not be running after stop");
        }

        @Test
        @DisplayName("Should handle concurrent access to service status")
        void testConcurrentServiceStatusAccess() throws InterruptedException {
            final int numThreads = 10;
            final Thread[] threads = new Thread[numThreads];
            final boolean[] results = new boolean[numThreads];

            // Set service as running
            setServiceRunningFlag(true);

            // Create threads that check service status
            for (int i = 0; i < numThreads; i++) {
                final int index = i;
                threads[i] = new Thread(() -> results[index] = isRunning());
            }

            // Start all threads
            for (Thread thread : threads) {
                thread.start();
            }

            // Wait for all threads to complete
            for (Thread thread : threads) {
                thread.join();
            }

            // All threads should see the same result
            for (boolean result : results) {
                assertTrue(result, "All threads should see service as running");
            }
        }

        @Test
        @DisplayName("Should handle rapid state changes")
        void testRapidStateChanges() {
            for (int i = 0; i < 100; i++) {
                setServiceRunningFlag(true);
                assertTrue(isRunning(), "Service should be running on rapid change iteration " + i);

                setServiceRunningFlag(false);
                assertFalse(isRunning(), "Service should be stopped on rapid change iteration " + i);
            }
        }
    }

    @Nested
    @DisplayName("Fingerprint Tests")
    class FingerprintTests {

        @Test
        @DisplayName("Should load fingerprints successfully")
        void testLoadKeys() {
            var fingerPrints = getFingerPrints(hostKeyProvider);
            assertThat(fingerPrints.containsKey(SshFingerprint.DIGESTS.MD5), Matchers.is(true));
            assertThat(fingerPrints.containsKey(SshFingerprint.DIGESTS.SHA256), Matchers.is(true));
            assertThat(fingerPrints.get(SshFingerprint.DIGESTS.MD5), is(not(nullValue())));
            assertThat(fingerPrints.get(SshFingerprint.DIGESTS.SHA256), is(not(nullValue())));
            assertTrue(Files.isRegularFile(hostKeyDirectory.resolve("host-key")));
        }

        @Test
        @DisplayName("Should return non-null fingerprints map")
        void testFingerprintsNotNull() {
            var fingerPrints = getFingerPrints(hostKeyProvider);
            assertNotNull(fingerPrints, "Fingerprints map should not be null");
        }

        @Test
        @DisplayName("Should handle fingerprint generation with different service states")
        void testFingerprintsWithServiceState() {
            // Test when service is not running
            setServiceRunningFlag(false);
            var fingerprintsWhenStopped = getFingerPrints(hostKeyProvider);
            assertNotNull(fingerprintsWhenStopped, "Fingerprints should be available when service is stopped");

            // Test when service is running
            setServiceRunningFlag(true);
            var fingerprintsWhenRunning = getFingerPrints(hostKeyProvider);
            assertNotNull(fingerprintsWhenRunning, "Fingerprints should be available when service is running");

            // Fingerprints should be the same regardless of service state
            assertEquals(fingerprintsWhenStopped.size(), fingerprintsWhenRunning.size(),
                    "Fingerprints should be consistent regardless of service state");
        }
    }

    @Nested
    @DisplayName("Password Authentication Tests")
    class PasswordAuthTests {

        @Test
        void advertisesOnlyPasswordAuthentication(@TempDir Path sftpRoot) throws Exception {
            SshServer server = configuredServer(sftpRoot);

            assertEquals(List.of(UserAuthPasswordFactory.INSTANCE), server.getUserAuthFactories());
            assertSame(RejectAllPublickeyAuthenticator.INSTANCE, server.getPublickeyAuthenticator());
            assertTrue(server.getPasswordAuthenticator().authenticate("user", "pass", null));
            assertFalse(server.getPasswordAuthenticator().authenticate("user", "wrong", null));
            assertSame(hostKeyProvider, server.getKeyPairProvider());
            assertFalse(Files.exists(sftpRoot.resolve("SshDaemon")));
        }

        @Test
        void passwordLoginSupportsSftpWithTheStoredHostKey(@TempDir Path sftpRoot) throws Exception {
            var expectedHostKey = hostKeyProvider.loadKeys(null).get(0).getPublic();
            try (var server = configuredServer(sftpRoot);
                 var client = SshClient.setUpDefaultClient()) {
                server.setPort(0);
                server.start();
                client.setServerKeyVerifier((session, address, key) ->
                        KeyUtils.compareKeys(expectedHostKey, key));
                client.start();
                try (var session = client.connect("user", "127.0.0.1", server.getPort())
                        .verify(5, TimeUnit.SECONDS).getSession()) {
                    session.addPasswordIdentity("pass");
                    session.auth().verify(5, TimeUnit.SECONDS);
                    try (var sftp = SftpClientFactory.instance().createSftpClient(session)) {
                        try (var output = sftp.write("probe.txt")) {
                            output.write("sftp round trip".getBytes(StandardCharsets.UTF_8));
                        }
                        var originalTime = FileTime.from(Instant.parse("2005-04-03T02:01:00Z"));
                        sftp.setStat("probe.txt", new SftpClient.Attributes().modifyTime(originalTime));
                        assertEquals(originalTime, sftp.stat("probe.txt").getModifyTime());
                        assertEquals(originalTime, Files.getLastModifiedTime(sftpRoot.resolve("probe.txt")));
                        try (var input = sftp.read("probe.txt")) {
                            assertEquals("sftp round trip", new String(input.readAllBytes(), StandardCharsets.UTF_8));
                        }
                        assertEquals(originalTime, sftp.stat("probe.txt").getModifyTime());
                    }
                }
            }
            var reloadedKeys = new SimpleGeneratorHostKeyProvider(hostKeyProvider.getPath());
            assertTrue(KeyUtils.compareKeys(expectedHostKey, reloadedKeys.loadKeys(null).get(0).getPublic()));
        }

        private SshServer configuredServer(Path sftpRoot) throws ReflectiveOperationException {
            var daemon = new SshDaemon("127.0.0.1", 2222, "user", "pass",
                    sftpRoot.toString(), hostKeyProvider);
            Field serverField = SshDaemon.class.getDeclaredField("sshd");
            serverField.setAccessible(true);
            return (SshServer) serverField.get(daemon);
        }

        @Test
        void anEmptyPasswordPreventsStartup(@TempDir Path sftpRoot) {
            assertThrows(IllegalArgumentException.class, () -> new SshDaemon("127.0.0.1",
                    2222, "user", "", sftpRoot.toString(), hostKeyProvider));
        }
    }

    @Nested
    @DisplayName("Constructor Tests")
    class ConstructorTests {

        @Test
        @DisplayName("Should create SshDaemon with default constructor")
        void testDefaultConstructor() {
            assertDoesNotThrow(() -> new SshDaemon(),
                    "Default constructor should not throw exception");
        }

        @Test
        @DisplayName("Should validate port range in constructor")
        void testPortValidation(@TempDir Path tempDir) {
            // Test valid ports
            assertDoesNotThrow(() -> new SshDaemon("127.0.0.1", 1024, "user", "pass",
                            tempDir.toString(), hostKeyProvider),
                    "Port 1024 should be valid");
            assertDoesNotThrow(() -> new SshDaemon("127.0.0.1", 65535, "user", "pass",
                            tempDir.toString(), hostKeyProvider),
                    "Port 65535 should be valid");

            // Test invalid ports
            assertThrows(IllegalArgumentException.class,
                    () -> new SshDaemon("127.0.0.1", 1023, "user", "pass", tempDir.toString(), hostKeyProvider),
                    "Port 1023 should be invalid");
            assertThrows(IllegalArgumentException.class,
                    () -> new SshDaemon("127.0.0.1", 65536, "user", "pass", tempDir.toString(), hostKeyProvider),
                    "Port 65536 should be invalid");
            assertThrows(IllegalArgumentException.class,
                    () -> new SshDaemon("127.0.0.1", 0, "user", "pass", tempDir.toString(), hostKeyProvider),
                    "Port 0 should be invalid");
            assertThrows(IllegalArgumentException.class,
                    () -> new SshDaemon("127.0.0.1", -1, "user", "pass", tempDir.toString(), hostKeyProvider),
                    "Negative port should be invalid");
        }

        @Test
        @DisplayName("Should validate SFTP root path in constructor")
        void testSftpRootPathValidation() {
            // Test with non-existent path
            assertThrows(IllegalArgumentException.class,
                    () -> new SshDaemon("127.0.0.1", 2222, "user", "pass", "/definitely/does/not/exist", hostKeyProvider),
                    "Non-existent SFTP root path should throw exception");
        }
    }

    @Nested
    @DisplayName("Service Lifecycle Tests")
    class ServiceLifecycleTests {

        @Test
        @DisplayName("Should create service instances without errors")
        void testServiceCreation() {
            SshDaemon daemon1 = assertDoesNotThrow(() -> new SshDaemon(),
                    "Creating SshDaemon should not throw exception");
            assertNotNull(daemon1, "SshDaemon instance should not be null");

            SshDaemon daemon2 = assertDoesNotThrow(() -> new SshDaemon(),
                    "Creating multiple SshDaemon instances should not throw exception");
            assertNotNull(daemon2, "Second SshDaemon instance should not be null");
        }

        @Test
        @DisplayName("Should handle service state changes correctly")
        void testServiceStateManagement() {
            // Test initial state
            assertFalse(isRunning(), "Service should not be running initially");

            // Simulate service start
            setServiceRunningFlag(true);
            assertTrue(isRunning(), "Service should be running after start");

            // Simulate service stop
            setServiceRunningFlag(false);
            assertFalse(isRunning(), "Service should not be running after stop");
        }
    }

    @Nested
    @DisplayName("Integration Tests")
    class IntegrationTests {

        @Test
        @DisplayName("Should maintain service state consistency")
        void testServiceStateConsistency() {
            // Initial state
            assertFalse(isRunning());

            // Simulate service lifecycle
            setServiceRunningFlag(true);  // Service starts
            assertTrue(isRunning());

            // Get fingerprints while service is running
            var fingerprints = getFingerPrints(hostKeyProvider);
            assertNotNull(fingerprints);

            setServiceRunningFlag(false); // Service stops
            assertFalse(isRunning());

            // Fingerprints should still be available
            var fingerprintsAfterStop = getFingerPrints(hostKeyProvider);
            assertNotNull(fingerprintsAfterStop);
        }

        @Test
        @DisplayName("Should handle multiple service state changes")
        void testMultipleServiceStateChanges() {
            for (int i = 0; i < 5; i++) {
                setServiceRunningFlag(true);
                assertTrue(isRunning(), "Service should be running on iteration " + i);

                // Check that other methods still work
                var fingerprints = getFingerPrints(hostKeyProvider);
                assertTrue(fingerprints.containsKey(SshFingerprint.DIGESTS.SHA256),
                        "Host fingerprint should be available on iteration " + i);

                setServiceRunningFlag(false);
                assertFalse(isRunning(), "Service should be stopped on iteration " + i);
            }
        }

        @Test
        @DisplayName("Should handle service state with static method interactions")
        void testServiceStateWithStaticMethods() {
            // Test all static methods work when service is stopped
            setServiceRunningFlag(false);
            assertFalse(isRunning());
            assertNotNull(getFingerPrints(hostKeyProvider));

            // Test all static methods work when service is running
            setServiceRunningFlag(true);
            assertTrue(isRunning());
            assertNotNull(getFingerPrints(hostKeyProvider));
        }
    }

    // Helper methods for testing
    private void resetServiceRunningFlag() {
        setServiceRunningFlag(false);
    }

    private void setServiceRunningFlag(boolean value) {
        try {
            Field field = SshDaemon.class.getDeclaredField("isServiceRunning");
            field.setAccessible(true);
            field.setBoolean(null, value);
        } catch (Exception e) {
            throw new RuntimeException("Failed to set service running flag", e);
        }
    }
}
