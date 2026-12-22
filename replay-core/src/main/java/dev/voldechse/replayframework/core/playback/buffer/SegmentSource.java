package dev.voldechse.replayframework.core.playback.buffer;

import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.playback.cache.SegmentFrames;
import java.io.IOException;

/** Where the segments of a track come from. */
@FunctionalInterface
public interface SegmentSource {

    /** Reads and decodes a segment. Blocks. */
    LoadedSegment read(SegmentCache.SegmentRef segment) throws IOException;

    /**
     * A segment that was read.
     *
     * @param segment the segment
     * @param frames its frames
     * @param fetched whether it came from storage rather than from the disk cache
     * @param cacheNanos time to find or fetch the file
     * @param decodeNanos time to decode it
     */
    record LoadedSegment(
            SegmentCache.SegmentRef segment,
            SegmentFrames frames,
            boolean fetched,
            long cacheNanos,
            long decodeNanos) {
    }
}
