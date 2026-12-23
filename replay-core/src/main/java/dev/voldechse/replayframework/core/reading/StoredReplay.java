package dev.voldechse.replayframework.core.reading;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader.VerifiedReplay;
import dev.voldechse.replayframework.core.reading.track.TrackOpener;
import dev.voldechse.replayframework.core.reading.track.TrackReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A replay in its store, with its tracks. Each track is opened when somebody
 * first reads it, and then everybody reads it through the same reader. What
 * the frames mean is not known here, so it also reads replays of adapters
 * this server does not have.
 */
public final class StoredReplay {

    private final VerifiedReplay replay;
    private final TrackOpener opener;
    private final Map<TrackKey, Opened> tracks = new LinkedHashMap<>();

    /**
     * @param replay the verified manifest and its store
     * @param opener opens the tracks
     */
    public StoredReplay(VerifiedReplay replay, TrackOpener opener) {
        this.replay = Objects.requireNonNull(replay, "replay");
        this.opener = Objects.requireNonNull(opener, "opener");
        replay.manifest().tracks().forEach(track -> tracks.put(track.key(), new Opened(track)));
    }

    /** The replay with its verified manifest. */
    public VerifiedReplay verified() {
        return replay;
    }

    /** The replay's ID. */
    public ReplayId id() {
        return replay.replayId();
    }

    /** The replay's manifest. */
    public ReplayManifest manifest() {
        return replay.manifest();
    }

    /** The reader of a track of this replay. Blocks while the track is opened. */
    public TrackReader track(TrackSpec track) throws IOException {
        Opened opened = tracks.get(Objects.requireNonNull(track, "track").key());
        if (opened == null) {
            throw new IllegalArgumentException("the replay has no track " + track.key());
        }
        return opened.reader();
    }

    private final class Opened {
        private final TrackSpec track;
        private TrackReader reader;

        private Opened(TrackSpec track) {
            this.track = track;
        }

        private synchronized TrackReader reader() throws IOException {
            if (reader == null) {
                reader = opener.open(replay, track);
            }
            return reader;
        }
    }
}
