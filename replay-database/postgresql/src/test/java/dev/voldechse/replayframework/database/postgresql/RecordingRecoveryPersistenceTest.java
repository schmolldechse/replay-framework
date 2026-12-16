package dev.voldechse.replayframework.database.postgresql;

import com.google.inject.Guice;
import com.google.inject.Injector;
import com.zaxxer.hikari.HikariDataSource;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.recording.ReplayFailureCode;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.recording.RecordingRecoveryService;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PostgreSQL contract test for startup recovery of an expired recording lease.
 *
 * <p>Set {@code REPLAY_POSTGRES_JDBC_URL}, {@code REPLAY_POSTGRES_USERNAME} and
 * {@code REPLAY_POSTGRES_PASSWORD} to run it against a disposable database.</p>
 */
class RecordingRecoveryPersistenceTest {
    private static final Instant NOW = Instant.parse("2026-08-25T10:00:00Z");

    private Injector injector;
    private HibernateSessionFactory sessionFactory;
    private HikariDataSource dataSource;
    private ReplayRepository replayRepository;
    private LeaseRepository leaseRepository;
    private ReplayId created;

    @BeforeEach
    void setUp() {
        String jdbcUrl = System.getenv("REPLAY_POSTGRES_JDBC_URL");
        Assumptions.assumeTrue(
                jdbcUrl != null && !jdbcUrl.isBlank(),
                "REPLAY_POSTGRES_JDBC_URL is not configured");

        String username = System.getenv().getOrDefault("REPLAY_POSTGRES_USERNAME", "postgres");
        String password = System.getenv().getOrDefault("REPLAY_POSTGRES_PASSWORD", "postgres");
        PostgresModule.Configuration configuration = new PostgresModule.Configuration(
                jdbcUrl,
                username,
                password,
                0,
                4,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofMinutes(5),
                Duration.ofMinutes(30),
                Duration.ofSeconds(30),
                Duration.ofSeconds(20),
                2,
                16);
        injector = Guice.createInjector(new PostgresModule(configuration));
        sessionFactory = injector.getInstance(HibernateSessionFactory.class);
        dataSource = injector.getInstance(HikariDataSource.class);
        replayRepository = injector.getInstance(ReplayRepository.class);
        leaseRepository = injector.getInstance(LeaseRepository.class);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (created != null && dataSource != null) {
            try (Connection connection = dataSource.getConnection();
                    PreparedStatement statement = connection.prepareStatement(
                            "delete from replay where id = ?")) {
                statement.setObject(1, created.value());
                statement.executeUpdate();
            }
        }
        if (sessionFactory != null) {
            sessionFactory.close();
        }
        if (dataSource != null) {
            dataSource.close();
        }
    }

    @Test
    void expiredLeaseIsMarkedFailedAndReleased(@TempDir Path temporaryDirectory) {
        created = ReplayId.random();
        replayRepository.create(new ReplayRepository.ReplayCreate(
                created,
                "Recovery replay",
                "expired lease",
                "paper-26_2",
                774,
                1,
                1,
                ReplayStorageBackend.LOCAL,
                "recovery/" + created,
                NOW.minus(Duration.ofHours(2)),
                Document.empty())).toCompletableFuture().join();
        replayRepository.transition(new ReplayRepository.ReplayTransition(
                created,
                RecordingStatus.INITIALIZING,
                RecordingStatus.RECORDING,
                Optional.of(NOW.minus(Duration.ofHours(2))),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty())).toCompletableFuture().join();
        UUID runtimeInstanceId = UUID.randomUUID();
        leaseRepository.acquire(new LeaseRepository.LeaseAcquire(
                created,
                runtimeInstanceId,
                NOW.minus(Duration.ofHours(2)),
                NOW.minus(Duration.ofHours(1)),
                NOW.minus(Duration.ofMinutes(30)))).toCompletableFuture().join();

        ReplayArtifactReader reader = new ReplayArtifactReader(
                new MissingStorage(),
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                Runnable::run,
                temporaryDirectory.resolve("reader-work"),
                new ReplayDiagnostics());
        RecordingRecoveryService service = new RecordingRecoveryService(
                leaseRepository,
                replayRepository,
                reader,
                Clock.fixed(NOW, ZoneOffset.UTC),
                Runnable::run,
                Duration.ofMinutes(30),
                id -> false);

        RecordingRecoveryService.RecoveryReport report = service
                .recoverExpired(NOW)
                .toCompletableFuture()
                .join();

        assertEquals(1, report.expiredLeases());
        assertEquals(List.of(created), report.failed());
        ReplayRepository.ReplayRow row = replayRepository.find(created)
                .toCompletableFuture()
                .join()
                .orElseThrow();
        assertEquals(RecordingStatus.FAILED, row.status());
        assertEquals(Optional.of(ReplayFailureCode.SERVER_CRASH), row.failureCode());
        assertTrue(leaseRepository.findExpired(NOW).toCompletableFuture().join().isEmpty());
    }

    @Test
    void anAvailableReplayCarriesTheDigestOfItsManifest() {
        created = ReplayId.random();
        Instant start = NOW.minus(Duration.ofHours(1));
        replayRepository.create(new ReplayRepository.ReplayCreate(
                created, "Digest replay", "", "paper-26_2", 774, 1, 1, ReplayStorageBackend.LOCAL,
                "digest/" + created, start, Document.empty())).toCompletableFuture().join();
        replayRepository.transition(transition(
                RecordingStatus.INITIALIZING, RecordingStatus.RECORDING,
                Optional.of(start), Optional.empty(), Optional.empty())).toCompletableFuture().join();
        replayRepository.transition(transition(
                RecordingStatus.RECORDING, RecordingStatus.FINALIZING,
                Optional.empty(), Optional.empty(), Optional.empty())).toCompletableFuture().join();
        assertTrue(replayRepository.find(created).toCompletableFuture().join().orElseThrow()
                .manifestSha256().isEmpty());

        String digest = "ab".repeat(32);
        replayRepository.transition(transition(
                RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE,
                Optional.empty(), Optional.of(ReplayCompletionReason.MANUAL),
                Optional.of(new ReplayRepository.ReplayMetrics(1L, 2L, 3L, 4L, 5L, digest))))
                .toCompletableFuture().join();

        assertEquals(Optional.of(digest), replayRepository.find(created).toCompletableFuture().join()
                .orElseThrow().manifestSha256());
    }

    private ReplayRepository.ReplayTransition transition(
            RecordingStatus from,
            RecordingStatus to,
            Optional<Instant> startedAt,
            Optional<ReplayCompletionReason> reason,
            Optional<ReplayRepository.ReplayMetrics> metrics) {
        return new ReplayRepository.ReplayTransition(
                created, from, to, startedAt,
                to == RecordingStatus.AVAILABLE ? Optional.of(NOW) : Optional.empty(),
                reason, Optional.empty(), metrics);
    }

    private static final class MissingStorage implements ReplayStorage {
        @Override
        public CompletionStage<StagingReplay> stage(ReplayId replayId) {
            return CompletableFuture.failedFuture(new IllegalStateException("missing replay"));
        }

        @Override
        public CompletionStage<Void> put(StagingReplay staging, ArtifactKey key, Path source) {
            return CompletableFuture.failedFuture(new IllegalStateException("missing replay"));
        }

        @Override
        public CompletionStage<Void> publish(StagingReplay staging) {
            return CompletableFuture.failedFuture(new IllegalStateException("missing replay"));
        }

        @Override
        public CompletionStage<Path> fetch(
                ReplayId replayId,
                ArtifactKey key,
                Optional<ByteRange> range,
                Path target) {
            return CompletableFuture.failedFuture(new IllegalStateException("missing replay"));
        }

        @Override
        public CompletionStage<Boolean> exists(ReplayId replayId, ArtifactKey key) {
            return CompletableFuture.completedFuture(false);
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return CompletableFuture.completedFuture(null);
        }
    }
}
