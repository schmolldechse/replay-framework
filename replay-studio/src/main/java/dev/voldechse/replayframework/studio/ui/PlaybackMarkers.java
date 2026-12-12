package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.text.format.TextColor;

/** The markers of the replay each viewer is watching, loaded when the replay opens. */
public final class PlaybackMarkers {
    private static final Logger LOGGER = Logger.getLogger(PlaybackMarkers.class.getName());

    /** A marker with the colour of its tick. */
    public record Tick(Marker marker, TextColor color) {
        public Tick {
            Objects.requireNonNull(marker, "marker");
            Objects.requireNonNull(color, "color");
        }
    }

    private final ReplayMetadataService metadata;
    private final Map<UUID, List<Tick>> byViewer = new ConcurrentHashMap<>();

    public PlaybackMarkers(ReplayMetadataService metadata) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    /**
     * Loads the markers of a replay for a viewer. A replay without markers, or one whose metadata
     * cannot be read, has none; this never fails the playback.
     *
     * @param viewerId the viewer
     * @param replayId the replay
     * @param loaded called once the markers are there, so that the overlay can draw them
     */
    public void load(UUID viewerId, ReplayId replayId, Consumer<List<Tick>> loaded) {
        Objects.requireNonNull(viewerId, "viewerId");
        Objects.requireNonNull(replayId, "replayId");
        byViewer.remove(viewerId);
        metadata.get(replayId).whenComplete((current, failure) -> {
            if (failure != null) {
                LOGGER.log(Level.FINE, "Markers of replay " + replayId + " could not be read", failure);
                return;
            }
            List<Tick> ticks = current.value(ReplayMarkers.KEY).orElse(List.of()).stream()
                    .sorted(Comparator.comparing(Marker::at))
                    .map(marker -> new Tick(marker, MarkerStyle.color(marker.style())))
                    .toList();
            byViewer.put(viewerId, ticks);
            loaded.accept(ticks);
        });
    }

    /** @return the markers of the viewer's replay in order of time, empty when there are none */
    public List<Tick> get(UUID viewerId) {
        return byViewer.getOrDefault(viewerId, List.of());
    }

    /** Forgets the markers of a viewer who left. */
    public void clear(UUID viewerId) {
        byViewer.remove(viewerId);
    }
}
