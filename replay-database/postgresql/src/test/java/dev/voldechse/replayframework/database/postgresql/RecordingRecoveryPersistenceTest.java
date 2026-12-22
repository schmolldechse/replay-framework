package dev.voldechse.replayframework.database.postgresql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.inject.Guice;
import com.google.inject.Injector;
import com.zaxxer.hikari.HikariDataSource;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.recording.recovery.RecordingRecoveryService;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.identity.StoreId;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
                Duration.ofSeconds(20));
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
                NOW.minus(Duration.ofHours(2)),
                Document.empty()));
        replayRepository.transition(new ReplayRepository.ReplayTransition(
                created,
                RecordingStatus.INITIALIZING,
                RecordingStatus.RECORDING,
                Optional.of(NOW.minus(Duration.ofHours(2))),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()));
        UUID runtimeInstanceId = UUID.randomUUID();
        leaseRepository.acquire(new LeaseRepository.LeaseAcquire(
                created,
                runtimeInstanceId,
                NOW.minus(Duration.ofHours(2)),
                NOW.minus(Duration.ofHours(1)),
                NOW.minus(Duration.ofMinutes(30))));

        ReplayArtifactReader reader = new ReplayArtifactReader(
                new ReplayStores(Map.of("main", new LocalReplayStorage(temporaryDirectory.resolve("storage"))), "main"),
                replayRepository,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("reader-work"),
                new ReplayDiagnostics());
        RecordingRecoveryService service = new RecordingRecoveryService(
                leaseRepository,
                replayRepository,
                reader,
                Clock.fixed(NOW, ZoneOffset.UTC),
                Duration.ofMinutes(30),
                id -> false);

        RecordingRecoveryService.RecoveryReport report = service
                .recoverExpired(NOW);

        assertEquals(1, report.expiredLeases());
        assertEquals(List.of(created), report.failed());
        ReplayRepository.ReplayRow row = replayRepository.find(created)
                .orElseThrow();
        assertEquals(RecordingStatus.FAILED, row.status());
        assertEquals(Optional.of(ReplayFailureCode.SERVER_CRASH), row.failureCode());
        assertTrue(leaseRepository.findExpired(NOW).isEmpty());
    }

    @Test
    void anAvailableReplayCarriesTheDigestOfItsManifest() {
        created = ReplayId.random();
        Instant start = NOW.minus(Duration.ofHours(1));
        replayRepository.create(new ReplayRepository.ReplayCreate(
                created, "Digest replay", "", "paper-26_2", 774, 1, 1, start, Document.empty()));
        replayRepository.transition(transition(
                RecordingStatus.INITIALIZING, RecordingStatus.RECORDING,
                Optional.of(start), Optional.empty(), Optional.empty()));
        replayRepository.transition(transition(
                RecordingStatus.RECORDING, RecordingStatus.FINALIZING,
                Optional.empty(), Optional.empty(), Optional.empty()));
        assertTrue(replayRepository.find(created).orElseThrow()
                .manifestSha256().isEmpty());

        String digest = "ab".repeat(32);
        StoreId store = StoreId.random();
        replayRepository.place(created, store);
        replayRepository.transition(available(digest));

        ReplayRepository.ReplayRow available = replayRepository.find(created).orElseThrow();
        assertEquals(Optional.of(digest), available.manifestSha256());
        assertEquals(Optional.of(store), available.store());
    }

    @Test
    void aReplayIsPlacedInOneStoreAfterItsRecordingAndBeforeItIsAvailable() {
        created = ReplayId.random();
        StoreId store = StoreId.random();
        Instant start = NOW.minus(Duration.ofHours(1));
        assertThrows(ReplayNotFoundException.class, () -> replayRepository.place(created, store));
        replayRepository.create(new ReplayRepository.ReplayCreate(
                created, "Placed replay", "", "paper-26_2", 774, 1, 1, start, Document.empty()));
        replayRepository.transition(transition(
                RecordingStatus.INITIALIZING, RecordingStatus.RECORDING,
                Optional.of(start), Optional.empty(), Optional.empty()));
        assertThrows(ReplayStateException.class, () -> replayRepository.place(created, store));
        replayRepository.transition(transition(
                RecordingStatus.RECORDING, RecordingStatus.FINALIZING,
                Optional.empty(), Optional.empty(), Optional.empty()));

        assertThrows(ReplayStorageException.class, () -> replayRepository.transition(available("ab".repeat(32))),
                "the database refuses an available replay without a store");
        assertEquals(Optional.of(store), replayRepository.place(created, store).store());
        assertEquals(Optional.of(store), replayRepository.place(created, store).store(), "a repeated attempt");
        assertThrows(IllegalStateException.class, () -> replayRepository.place(created, StoreId.random()));

        assertEquals(Optional.of(store), replayRepository.find(created).orElseThrow().store());
    }

    private ReplayRepository.ReplayTransition available(String digest) {
        return transition(
                RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE,
                Optional.empty(), Optional.of(ReplayCompletionReason.MANUAL),
                Optional.of(new ReplayRepository.ReplayMetrics(1L, 2L, 3L, 4L, 5L, digest)));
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
}
