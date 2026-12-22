package dev.voldechse.replayframework.core.recording.publication;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.core.metadata.DefaultReplayMetadataService;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.TestMetadata;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class MetadataMarkerWriterTest {
    private static final Key KIND = Key.key("test", "kill");

    private static Marker marker(int seconds) {
        return new Marker(Duration.ofSeconds(seconds), KIND, Document.empty(), Optional.empty());
    }

    @Test
    void writesAllMarkersInOrderOfTimeAsPartOfWhatWasRecorded() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        MetadataMarkerWriter writer = new MetadataMarkerWriter(repository);

        writer.write(replayId, List.of(marker(30), marker(10)));

        assertEquals(0L, repository.current().revision());
        assertEquals(List.of(Duration.ofSeconds(10), Duration.ofSeconds(30)), read(repository).stream().map(Marker::at).toList());
    }

    @Test
    void writingTheSameMarkersAgainChangesNothing() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        MetadataMarkerWriter writer = new MetadataMarkerWriter(repository);

        writer.write(replayId, List.of(marker(10), marker(10)));
        writer.write(replayId, List.of(marker(10), marker(10)));

        assertEquals(2, read(repository).size());
    }

    @Test
    void aMarkerReadBackFromStoredJsonIsNotAddedAgain() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        MetadataMarkerWriter writer = new MetadataMarkerWriter(repository);
        Marker marker = new Marker(Duration.ofNanos(12_345_678_901L), KIND,
                Document.builder().put("weapon", "bow").put("count", 3).put("distance", 1.5d).build(),
                Optional.of("<red>"));

        writer.write(replayId, List.of(marker));
        repository.storeAsJson();
        writer.write(replayId, List.of(marker));

        assertEquals(1, read(repository).size());
    }

    @Test
    void writesNothingWithoutMarkers() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        MetadataMarkerWriter writer = new MetadataMarkerWriter(repository);

        writer.write(replayId, List.of());

        assertEquals(Document.empty(), repository.current().values());
    }

    @Test
    void keepsTheMarkersSomeoneElseStoredMeanwhile() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.of(
                ReplayMarkers.KEY.key().asString(), ReplayMarkers.KEY.codec().encode(List.of(marker(5)))));

        new MetadataMarkerWriter(repository).write(replayId, List.of(marker(30)));

        assertEquals(List.of(Duration.ofSeconds(5), Duration.ofSeconds(30)),
                read(repository).stream().map(Marker::at).toList());
    }

    @Test
    void aLongRecordingWithManyMarkersLeavesNoHistory() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        MetadataMarkerWriter writer = new MetadataMarkerWriter(repository);
        List<Marker> markers = new ArrayList<>();
        for (int second = 0; second < 200; second++) {
            markers.add(marker(second));
            writer.write(replayId, List.copyOf(markers));
        }

        assertEquals(200, read(repository).size());
        assertEquals(1, repository.history(replayId, OptionalLong.empty(), Integer.MAX_VALUE).size());
    }

    private static List<Marker> read(TestMetadata repository) {
        ReplayMetadata metadata = new DefaultReplayMetadataService(repository, new MetadataRegistry(new MarkerRegistry()), Runnable::run)
                .get(repository.current().replayId()).toCompletableFuture().join();
        return metadata.value(ReplayMarkers.KEY).orElseThrow();
    }
}
