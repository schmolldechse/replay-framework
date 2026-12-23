package dev.voldechse.replayframework.storage.sftp;

import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.ReplayStorageContract;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SftpReplayStorageTest extends ReplayStorageContract {

    private static final List<SftpReplayStorage> BACKENDS = new CopyOnWriteArrayList<>();
    private static TestSftpServer server;
    private SftpStorageConfiguration configuration;
    private Path forbiddenRoot;

    @BeforeAll
    static void startServer(@TempDir Path directory) throws Exception {
        server = TestSftpServer.start(directory);
    }

    @Override
    protected ReplayStorage createStorage(Path root) {
        forbiddenRoot = root;
        configuration = configuredBuilder(server.knownHosts())
                .basePath("/contract-" + System.nanoTime())
                .privateKey(server.privateKey())
                .build();

        return reopenStorage();
    }

    @Override
    protected ReplayStorage reopenStorage() {
        SftpReplayStorage backend = new SftpReplayStorage(configuration, forbiddenRoot);
        BACKENDS.add(backend);
        return backend;
    }

    @AfterAll
    static void closeBackendsAndStopServer() throws IOException {
        IOException failure = null;
        for (SftpReplayStorage current : BACKENDS) {
            try {
                current.close();
            } catch (IOException | RuntimeException exception) {
                if (failure == null) {
                    failure = new IOException("SFTP storage close failed", exception);
                } else {
                    failure.addSuppressed(exception);
                }
            }
        }
        BACKENDS.clear();
        server.close();
        if (failure != null) {
            throw failure;
        }
    }

    @Test
    void rejectsMissingKnownHostsBeforeOpeningAConnection() {
        Path missingKnownHosts = root.resolve("missing-known-hosts");

        assertThrows(IllegalArgumentException.class, () -> configuredBuilder(missingKnownHosts)
                .privateKey(server.privateKey())
                .build());
    }

    @Test
    void rejectsAnUntrustedHostKeyWithoutATrustAllFallback() throws IOException {
        Path untrustedKnownHosts = root.resolve("untrusted-known-hosts");
        Files.writeString(untrustedKnownHosts, Files.readString(server.knownHosts())
                .replace(":" + server.port(), ":" + (server.port() + 1)));

        SftpReplayStorage untrustedBackend = new SftpReplayStorage(
                configuredBuilder(untrustedKnownHosts)
                        .privateKey(server.privateKey())
                        .build());
        try {
            assertThrows(IOException.class, () -> untrustedBackend
                    .stage(dev.voldechse.replayframework.api.id.ReplayId.parse(
                            "22222222-2222-2222-2222-222222222222")));
        } finally {
            untrustedBackend.close();
        }
    }

    @Test
    void redactsSecretsFromConfigurationDiagnostics() {
        String password = "not-for-logs";
        SftpStorageConfiguration configuration = configuredBuilder(server.knownHosts())
                .password(password)
                .build();

        String diagnostic = configuration.toString();
        assertFalse(diagnostic.contains(password));
        assertTrue(diagnostic.contains("authenticationMethod=PASSWORD"));
    }

    private static SftpStorageConfiguration.Builder configuredBuilder(Path knownHosts) {
        return SftpStorageConfiguration.builder()
                .host(TestSftpServer.HOST)
                .port(server.port())
                .username(TestSftpServer.USER)
                .basePath("/replays")
                .knownHostsFile(knownHosts)
                .poolSize(2)
                .acquireTimeout(Duration.ofSeconds(5))
                .connectTimeout(Duration.ofSeconds(10))
                .operationTimeout(Duration.ofSeconds(30))
                .closeTimeout(Duration.ofSeconds(10))
                .maxAttempts(1)
                .baseBackoff(Duration.ofMillis(1))
                .maxBackoff(Duration.ofMillis(1));
    }
}
