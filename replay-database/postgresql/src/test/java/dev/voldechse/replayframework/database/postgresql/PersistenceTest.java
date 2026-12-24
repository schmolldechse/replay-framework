package dev.voldechse.replayframework.database.postgresql;

import com.google.inject.Guice;
import com.google.inject.Injector;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository.FailureDetails;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayCreate;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayMetrics;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayTransition;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.time.Instant;
import java.util.Optional;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

/** Starts the persistence on a database of its own for every test. */
public abstract class PersistenceTest {

    protected static final Instant CREATED = Instant.parse("2026-12-23T12:00:00Z");
    protected static final String DIGEST = "ab".repeat(32);
    protected static final ReplayMetadataKey<String> ARENA = ReplayMetadataKey.of(
            Key.key("example:arena"), String.class, QueryCapabilities.of(
                    QueryCapabilities.Operation.EQUALITY,
                    new QueryCapabilities.Operation[] {
                            QueryCapabilities.Operation.EXISTENCE, QueryCapabilities.Operation.ORDERING}));

    protected TestDatabase database;
    protected ReplayRepository replays;
    protected MetadataRepository metadata;
    protected LeaseRepository leases;
    protected MetadataRegistry registry;
    private Database transactions;

    @BeforeEach
    void start() {
        database = TestDatabase.create();
        Injector injector = Guice.createInjector(new PostgresModule(Database.open(database.settings())));
        replays = injector.getInstance(ReplayRepository.class);
        metadata = injector.getInstance(MetadataRepository.class);
        leases = injector.getInstance(LeaseRepository.class);
        registry = injector.getInstance(MetadataRegistry.class);
        transactions = injector.getInstance(Database.class);
        registry.register(TestPlugin.enabled(), ARENA);
    }

    @AfterEach
    void stop() {
        if (transactions != null) {
            transactions.close();
        }
    }

    protected static Document arena(String name) {
        return Document.of("example:arena", StringNode.of(name));
    }

    protected final ReplayId create(String title, Document values) {
        ReplayId id = ReplayId.random();
        replays.create(new ReplayCreate(id, title, "", "paper-26_2", 776, 1, 1, CREATED, values));
        return id;
    }

    /** Moves a replay on, with what the next state needs. */
    protected final ReplayRow move(ReplayId id, RecordingStatus from, RecordingStatus to) {
        boolean available = to == RecordingStatus.AVAILABLE;
        return replays.transition(new ReplayTransition(id, from, to,
                to == RecordingStatus.RECORDING ? Optional.of(CREATED.plusSeconds(1)) : Optional.empty(),
                available ? Optional.of(CREATED.plusSeconds(61)) : Optional.empty(),
                available ? Optional.of(ReplayCompletionReason.MANUAL) : Optional.empty(),
                Optional.empty(),
                available ? Optional.of(new ReplayMetrics(60_000_000_000L, 2, 3, 4, 5, DIGEST)) : Optional.empty()));
    }

    protected final ReplayRow fail(ReplayId id, RecordingStatus from, FailureDetails failure) {
        return replays.transition(new ReplayTransition(id, from, RecordingStatus.FAILED,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(failure), Optional.empty()));
    }

    /** Takes a replay from its creation to the catalog. */
    protected final ReplayId available(String title, Document values) {
        ReplayId id = create(title, values);
        move(id, RecordingStatus.INITIALIZING, RecordingStatus.RECORDING);
        move(id, RecordingStatus.RECORDING, RecordingStatus.FINALIZING);
        replays.place(id, StoreId.random());
        move(id, RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE);
        return id;
    }
}
