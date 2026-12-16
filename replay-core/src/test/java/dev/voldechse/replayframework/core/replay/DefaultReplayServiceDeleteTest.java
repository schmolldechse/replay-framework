package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DefaultReplayServiceDeleteTest {

    @Test
    void deletesAFailedReplayThroughDeleting() {
        Fixture fixture = new Fixture(RecordingStatus.FAILED);

        fixture.service().delete(fixture.id).toCompletableFuture().join();

        assertEquals(List.of("FAILED->DELETING", "storage", "catalog"), fixture.steps);
    }

    @Test
    void deletesAnAvailableReplayThroughDeleting() {
        Fixture fixture = new Fixture(RecordingStatus.AVAILABLE);

        fixture.service().delete(fixture.id).toCompletableFuture().join();

        assertEquals(List.of("AVAILABLE->DELETING", "storage", "catalog"), fixture.steps);
    }

    @Test
    void refusesAReplayThatIsStillBeingRecorded() {
        Fixture fixture = new Fixture(RecordingStatus.RECORDING);

        CompletionException failure = assertThrows(CompletionException.class,
                () -> fixture.service().delete(fixture.id).toCompletableFuture().join());

        assertInstanceOf(ReplayStateException.class, failure.getCause());
        assertEquals(List.of(), fixture.steps);
    }

    @Test
    void reportsAReplayThatDoesNotExist() {
        Fixture fixture = new Fixture(null);

        CompletionException failure = assertThrows(CompletionException.class,
                () -> fixture.service().delete(fixture.id).toCompletableFuture().join());

        assertInstanceOf(ReplayNotFoundException.class, failure.getCause());
    }

    private static final class Fixture {
        private final ReplayId id = ReplayId.random();
        private final RecordingStatus status;
        private final List<String> steps = new ArrayList<>();

        private Fixture(RecordingStatus status) {
            this.status = status;
        }

        DefaultReplayService service() {
            return new DefaultReplayService(new Repository(), new Storage(),
                    () -> new AdapterDescriptor("paper-26_2", 782, 1, "0".repeat(64)),
                    new MetadataDecoder(new MetadataRegistry(new MarkerRegistry())));
        }

        private final class Repository implements ReplayRepository {
            @Override
            public CompletionStage<ReplayRow> create(ReplayCreate command) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<Optional<ReplayRow>> find(ReplayId replayId) {
                if (status == null) {
                    return CompletableFuture.completedFuture(Optional.empty());
                }
                Instant now = Instant.parse("2026-12-09T10:00:00Z");
                boolean failed = status == RecordingStatus.FAILED;
                return CompletableFuture.completedFuture(Optional.of(new ReplayRow(
                        replayId, "Title", "", status, Optional.empty(),
                        failed ? Optional.of(ReplayFailureCode.STORAGE_ERROR) : Optional.empty(),
                        failed ? Optional.of("disk full") : Optional.empty(),
                        "paper-26_2", 782, 1, 1, ReplayStorageBackend.LOCAL, "key", 0, 0, 0, 0, 0, Optional.empty(),
                        now, Optional.empty(), Optional.empty(), Document.empty(), 0, 0)));
            }

            @Override
            public CompletionStage<List<String>> metadataValues(Key key, int limit) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<ReplayPage<ReplayRow>> page(ReplayQuery query) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<ReplayRow> transition(ReplayTransition command) {
                if (command.expectedStatus() != status) {
                    return CompletableFuture.failedFuture(new ReplayStateException(
                            command.replayId(), command.expectedStatus()));
                }
                steps.add(command.expectedStatus() + "->" + command.nextStatus());
                return CompletableFuture.completedFuture(null);
            }

            @Override
            public CompletionStage<Void> delete(ReplayId replayId) {
                steps.add("catalog");
                return CompletableFuture.completedFuture(null);
            }
        }

        private final class Storage implements ReplayStorage {
            @Override
            public CompletionStage<StagingReplay> stage(ReplayId replayId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<Void> put(StagingReplay staging, ArtifactKey key, Path source) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<Void> publish(StagingReplay staging) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<Path> fetch(
                    ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<Boolean> exists(ReplayId replayId, ArtifactKey key) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<Void> delete(ReplayId replayId) {
                steps.add("storage");
                return CompletableFuture.completedFuture(null);
            }
        }
    }
}
