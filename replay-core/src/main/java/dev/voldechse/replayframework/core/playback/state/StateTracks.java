package dev.voldechse.replayframework.core.playback.state;

import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.core.playback.track.PositionReader;
import dev.voldechse.replayframework.core.playback.track.TrackReader;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Tracks that are read when somebody asks for a state at a position, not
 * while the replay plays. Each is opened with the first question to it. What
 * a question names, where a state begins and how frames become one is up to
 * the track type.
 *
 * @param <T> the track type
 * @param <Q> what a question names within a track
 */
public abstract class StateTracks<T extends TrackSpec, Q> implements AutoCloseable {

    private final Map<TrackKey, Kept> tracks = new LinkedHashMap<>();
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final Opener opener;
    private volatile boolean closed;

    /**
     * @param type the track type
     * @param manifest the replay
     * @param opener opens a track
     */
    protected StateTracks(Class<T> type, ReplayManifest manifest, Opener opener) {
        this.barriers = manifest.barriers();
        this.durationNanos = manifest.durationNanos();
        this.opener = Objects.requireNonNull(opener, "opener");
        manifest.tracks().stream().filter(type::isInstance).map(type::cast)
                .forEach(track -> tracks.put(track.key(), new Kept(track)));
    }

    /** Where the state at a position begins; empty when the track has none there. */
    protected abstract OptionalLong since(T track, long positionNanos);

    /** The state that frames describe. */
    protected abstract Optional<SubjectState> decode(Q asked, List<RawPacketFrame> frames);

    /** The tracks, without reading them. */
    protected final List<T> tracks() {
        return tracks.values().stream().map(kept -> kept.track).toList();
    }

    /**
     * Answers a question. Blocks while the track is read.
     *
     * @return the state; empty when the replay has no such track or no state there
     */
    protected final Optional<SubjectState> state(TrackKey key, Q asked, Duration position) throws IOException {
        Objects.requireNonNull(asked, "asked");
        Kept kept = tracks.get(key);
        if (closed) {
            throw new IllegalStateException("playback is closed");
        }
        return kept == null ? Optional.empty() : kept.state(asked, position.toNanos());
    }

    /** Ends the answering; a question being answered still gets its answer. */
    @Override
    public final void close() {
        closed = true;
    }

    /** Opens a track for reading. */
    @FunctionalInterface
    public interface Opener {
        TrackReader open(TrackSpec track) throws IOException;
    }

    /** One track with what was last read and decoded of it. */
    private final class Kept {
        private final T track;
        private final Map<Q, Optional<SubjectState>> states = new HashMap<>();
        private PositionReader reader;
        private PositionReader.Content content;

        private Kept(T track) {
            this.track = track;
        }

        private synchronized Optional<SubjectState> state(Q asked, long positionNanos) throws IOException {
            OptionalLong since = since(track, positionNanos);
            if (since.isEmpty()) {
                return Optional.empty();
            }
            if (reader == null) {
                reader = new PositionReader(opener.open(track), barriers, durationNanos);
            }
            PositionReader.Content read = reader.at(positionNanos, since.getAsLong());
            if (!read.sameAs(content)) {
                content = read;
                states.clear();
            }
            return states.computeIfAbsent(asked, wanted -> decode(wanted, read.frames()));
        }
    }
}
