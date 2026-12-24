package dev.voldechse.replayframework.core.reading.moment;

import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.core.reading.track.PositionReader;
import dev.voldechse.replayframework.core.reading.track.PositionReaders;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * The states that the tracks of one type hold. What a question names, where a
 * state begins and how frames become one is up to the track type.
 *
 * @param <T> the track type
 * @param <Q> what a question names within a track
 */
public abstract class StateTracks<T extends TrackSpec, Q> {

    private final Map<TrackKey, Kept> tracks = new HashMap<>();
    private final PositionReaders positions;

    /**
     * @param type the track type
     * @param manifest the replay
     * @param positions reads its tracks
     */
    protected StateTracks(Class<T> type, ReplayManifest manifest, PositionReaders positions) {
        this.positions = Objects.requireNonNull(positions, "positions");
        manifest.tracks().stream().filter(type::isInstance).map(type::cast)
                .forEach(track -> tracks.put(track.key(), new Kept(track)));
    }

    /** Where the state at a position begins, empty when the track has none there. */
    protected abstract OptionalLong since(T track, long positionNanos);

    /** The state that frames describe. */
    protected abstract Optional<SubjectState> decode(Q asked, List<RawPacketFrame> frames);

    /**
     * Answers a question. Blocks while the track is read.
     *
     * @return the state, empty when the replay has no such track or no state there
     */
    protected final Optional<SubjectState> state(TrackKey key, Q asked, Duration position) throws IOException {
        Objects.requireNonNull(asked, "asked");
        Kept kept = tracks.get(key);
        return kept == null ? Optional.empty() : kept.state(asked, position.toNanos());
    }

    /** One track with what was last read and decoded of it. */
    private final class Kept {
        private final T track;
        private final Map<Q, Optional<SubjectState>> states = new HashMap<>();
        private PositionReader.Content content;

        private Kept(T track) {
            this.track = track;
        }

        private synchronized Optional<SubjectState> state(Q asked, long positionNanos) throws IOException {
            OptionalLong since = since(track, positionNanos);
            if (since.isEmpty()) {
                return Optional.empty();
            }
            PositionReader.Content read = positions.of(track).at(positionNanos, since.getAsLong());
            if (!read.sameAs(content)) {
                content = read;
                states.clear();
            }
            return states.computeIfAbsent(asked, wanted -> decode(wanted, read.frames()));
        }
    }
}
