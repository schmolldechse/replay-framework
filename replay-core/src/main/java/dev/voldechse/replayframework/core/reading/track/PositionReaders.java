package dev.voldechse.replayframework.core.reading.track;

import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Reads the tracks of one replay at positions. A track is opened with the
 * first question about it, so what nobody asks for is never fetched.
 */
public final class PositionReaders {

    private final ReplayManifest manifest;
    private final Opener opener;
    private final Map<TrackKey, PositionReader> readers = new HashMap<>();

    /**
     * @param manifest the replay
     * @param opener opens a track of it
     */
    public PositionReaders(ReplayManifest manifest, Opener opener) {
        this.manifest = Objects.requireNonNull(manifest, "manifest");
        this.opener = Objects.requireNonNull(opener, "opener");
    }

    /** The reader of a track. Blocks while the track is opened. */
    public PositionReader of(TrackSpec track) throws IOException {
        // Opened outside the lock: a slow store must not hold up questions about other tracks.
        PositionReader known = known(track.key(), null);
        return known != null ? known : known(track.key(), new PositionReader(
                opener.open(track), manifest.barriers(), manifest.durationNanos()));
    }

    /** The reader that is kept for a track; the given one when there is none yet. */
    private synchronized PositionReader known(TrackKey track, PositionReader opened) {
        PositionReader known = readers.get(track);
        if (known == null && opened != null) {
            readers.put(track, opened);
            return opened;
        }
        return known;
    }

    /** Opens a track for reading. */
    @FunctionalInterface
    public interface Opener {
        TrackReader open(TrackSpec track) throws IOException;
    }
}
