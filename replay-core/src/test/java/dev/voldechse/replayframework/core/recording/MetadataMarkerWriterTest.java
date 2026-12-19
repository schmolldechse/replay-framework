package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.core.metadata.DefaultReplayMetadataService;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MetadataMarkerWriterTest {
    private static final Key KIND = Key.key("test", "kill");

    private static Marker marker(int seconds) {
        return new Marker(Duration.ofSeconds(seconds), KIND, Document.empty(), Optional.empty());
    }

    @Test
    void writesAllMarkersAsOneRevisionInOrderOfTime() {
        ReplayId replayId = ReplayId.random();
        Repository repository = new Repository(replayId, false);
        MetadataMarkerWriter writer = new MetadataMarkerWriter(
                new DefaultReplayMetadataService(repository, new MetadataRegistry(new MarkerRegistry())));

        writer.write(replayId, List.of(marker(30), marker(10))).toCompletableFuture().join();

        assertEquals(1, repository.applied);
        assertEquals(1L, repository.current.revision());
        assertEquals(List.of(Duration.ofSeconds(10), Duration.ofSeconds(30)), read(repository).stream().map(Marker::at).toList());
    }

    @Test
    void writingTheSameMarkersAgainChangesNothing() {
        ReplayId replayId = ReplayId.random();
        Repository repository = new Repository(replayId, false);
        MetadataMarkerWriter writer = new MetadataMarkerWriter(
                new DefaultReplayMetadataService(repository, new MetadataRegistry(new MarkerRegistry())));

        writer.write(replayId, List.of(marker(10), marker(10))).toCompletableFuture().join();
        writer.write(replayId, List.of(marker(10), marker(10))).toCompletableFuture().join();

        assertEquals(2, read(repository).size());
    }

    @Test
    void aMarkerReadBackFromStoredJsonIsNotAddedAgain() {
        ReplayId replayId = ReplayId.random();
        Repository repository = new Repository(replayId, false);
        MetadataMarkerWriter writer = new MetadataMarkerWriter(
                new DefaultReplayMetadataService(repository, new MetadataRegistry(new MarkerRegistry())));
        Marker marker = new Marker(Duration.ofNanos(12_345_678_901L), KIND,
                Document.builder().put("weapon", "bow").put("count", 3).put("distance", 1.5d).build(),
                Optional.of("<red>"));

        writer.write(replayId, List.of(marker)).toCompletableFuture().join();
        repository.storeAsJson();
        writer.write(replayId, List.of(marker)).toCompletableFuture().join();

        assertEquals(1, read(repository).size());
    }

    @Test
    void doesNotWriteARevisionWithoutMarkers() {
        ReplayId replayId = ReplayId.random();
        Repository repository = new Repository(replayId, false);
        MetadataMarkerWriter writer = new MetadataMarkerWriter(
                new DefaultReplayMetadataService(repository, new MetadataRegistry(new MarkerRegistry())));

        writer.write(replayId, List.of()).toCompletableFuture().join();

        assertEquals(0, repository.applied);
    }

    @Test
    void readsAgainAndMergesWhenSomeoneElseWroteInTheMeantime() {
        ReplayId replayId = ReplayId.random();
        Repository repository = new Repository(replayId, true);
        MetadataMarkerWriter writer = new MetadataMarkerWriter(
                new DefaultReplayMetadataService(repository, new MetadataRegistry(new MarkerRegistry())));

        writer.write(replayId, List.of(marker(30))).toCompletableFuture().join();

        assertEquals(2L, repository.current.revision());
        assertEquals(List.of(Duration.ofSeconds(5), Duration.ofSeconds(30)), read(repository).stream().map(Marker::at).toList());
    }

    private static List<Marker> read(Repository repository) {
        ReplayMetadata metadata = new DefaultReplayMetadataService(repository, new MetadataRegistry(new MarkerRegistry()))
                .get(repository.current.replayId()).toCompletableFuture().join();
        return metadata.value(ReplayMarkers.KEY).orElseThrow();
    }

    /** Keeps one snapshot; optionally refuses the first write because another revision came first. */
    private static final class Repository implements MetadataRepository {
        private MetadataSnapshot current;
        private boolean conflictOnce;
        private int applied;

        private Repository(ReplayId replayId, boolean conflictOnce) {
            this.current = new MetadataSnapshot(replayId, "Replay", "", 0L, Document.empty());
            this.conflictOnce = conflictOnce;
        }

        /** Replaces the values by what a database returns: parsed from JSON text. */
        private void storeAsJson() {
            var json = dev.voldechse.replayframework.api.document.format.json.JsonFormat.standard();
            Document parsed = (Document) json.read(json.write(
                    current.values(), dev.voldechse.replayframework.api.document.format.Style.COMPACT));
            current = new MetadataSnapshot(current.replayId(), "Replay", "", current.revision(), parsed);
        }

        @Override
        public CompletableFuture<Optional<MetadataSnapshot>> current(ReplayId replayId) {
            return CompletableFuture.completedFuture(Optional.of(current));
        }

        @Override
        public CompletableFuture<List<MetadataRevisionRow>> history(ReplayId replayId) {
            return CompletableFuture.completedFuture(List.of());
        }

        @Override
        public CompletableFuture<MetadataSnapshot> apply(MetadataWrite command) {
            if (conflictOnce) {
                conflictOnce = false;
                Document other = Document.of(ReplayMarkers.KEY.key().asString(),
                        ReplayMarkers.KEY.codec().encode(List.of(marker(5))));
                current = new MetadataSnapshot(current.replayId(), "Replay", "", current.revision() + 1, other);
                return CompletableFuture.failedFuture(new MetadataConflictException(
                        command.replayId(), command.expectedRevision(), command.expectedRevision() + 1));
            }
            applied++;
            current = command.nextSnapshot();
            return CompletableFuture.completedFuture(current);
        }
    }
}
