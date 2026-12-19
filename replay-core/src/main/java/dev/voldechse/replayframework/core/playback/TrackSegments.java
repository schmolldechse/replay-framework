package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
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
     * @throws java.util.concurrent.CompletionException when index and manifest disagree
     */
    public static List<SegmentCache.SegmentRef> of(
            ReplayManifest manifest, TrackDescriptor track, ReplayIndex index) {
        return TrackOpener.buildSegmentRefs(manifest, track, index);
    }
}
