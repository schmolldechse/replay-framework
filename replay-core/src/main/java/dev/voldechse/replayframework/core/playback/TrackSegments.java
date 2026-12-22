package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.util.List;

/** The segments of a track with their time windows, checked against its index. */
public final class TrackSegments {

    private TrackSegments() {
    }

    /**
     * Maps the segments of a track.
     *
     * @param manifest the replay's manifest
     * @param track a track of the manifest
     * @param index the track's index
     * @return the segments by ordinal
     * @throws CorruptReplayArtifactException when index and manifest disagree
     */
    public static List<SegmentCache.SegmentRef> of(
            ReplayManifest manifest, TrackSpec track, ReplayIndex index) throws CorruptReplayArtifactException {
        return TrackOpener.buildSegmentRefs(manifest, track, index);
    }
}
