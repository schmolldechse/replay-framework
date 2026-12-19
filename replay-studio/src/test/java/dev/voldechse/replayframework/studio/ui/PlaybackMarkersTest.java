package dev.voldechse.replayframework.studio.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevision;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

/** An answer belongs to the loading that asked for it. */
class PlaybackMarkersTest {
    private static final UUID VIEWER = UUID.randomUUID();
    private static final ReplayId FIRST = ReplayId.parse("11111111-1111-1111-1111-111111111111");
    private static final ReplayId SECOND = ReplayId.parse("22222222-2222-2222-2222-222222222222");

    @Test
    void aLateAnswerOfTheFirstReplayDoesNotShowInTheSecond() {
        Metadata metadata = new Metadata();
        PlaybackMarkers markers = new PlaybackMarkers(metadata);

        markers.load(VIEWER, FIRST, ticks -> { });
        markers.load(VIEWER, SECOND, ticks -> { });
        metadata.answers.get(SECOND).complete(metadataWith(SECOND, 20));
        metadata.answers.get(FIRST).complete(metadataWith(FIRST, 5));

        assertEquals(1, markers.get(VIEWER).size());
        assertEquals(Duration.ofSeconds(20), markers.get(VIEWER).getFirst().marker().at());
    }

    @Test
    void aLateAnswerDoesNotComeBackAfterClear() {
        Metadata metadata = new Metadata();
        PlaybackMarkers markers = new PlaybackMarkers(metadata);

        markers.load(VIEWER, FIRST, ticks -> { });
        markers.clear(VIEWER);
        metadata.answers.get(FIRST).complete(metadataWith(FIRST, 5));

        assertTrue(markers.get(VIEWER).isEmpty());
    }

    @Test
    void theAnswerOfTheCurrentLoadingIsRead() {
        Metadata metadata = new Metadata();
        PlaybackMarkers markers = new PlaybackMarkers(metadata);

        markers.load(VIEWER, FIRST, ticks -> { });
        metadata.answers.get(FIRST).complete(metadataWith(FIRST, 5));

        assertEquals(1, markers.get(VIEWER).size());
    }

    private static ReplayMetadata metadataWith(ReplayId replayId, int seconds) {
        Marker marker = new Marker(
                Duration.ofSeconds(seconds), Key.key("test", "kill"), Document.empty(), Optional.empty());
        return new ReplayMetadata(replayId, "title", "", 0L, Map.of(ReplayMarkers.KEY.key(), List.of(marker)));
    }

    /** Answers only when the test completes the future of a replay. */
    private static final class Metadata implements ReplayMetadataService {
        private final Map<ReplayId, CompletableFuture<ReplayMetadata>> answers = new HashMap<>();

        @Override
        public CompletionStage<ReplayMetadata> get(ReplayId replayId) {
            return answers.computeIfAbsent(replayId, ignored -> new CompletableFuture<>());
        }

        @Override
        public <T> void register(Plugin owner, ReplayMetadataKey<T> key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ReplayMetadataKey<?>> keys() {
            return List.of();
        }

        @Override
        public CompletionStage<ReplayMetadata> apply(MetadataMutation mutation) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<List<MetadataRevision>> history(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }
    }
}
