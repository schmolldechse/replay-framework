package dev.voldechse.replayframework.format.index;

/**
 * Where playback of a track resumes after one checkpoint barrier: the first
 * frame after it, and whether the track has a checkpoint there.
 *
 * <p>A track has one seek point per barrier of the recording, at the
 * barrier's ordinal in its index. When the barrier was is said by the
 * manifest, once for all tracks.</p>
 *
 * @param segmentOrdinal segment containing the first frame after the barrier
 * @param frameOffset offset of that frame in the uncompressed segment body
 * @param checkpointStored whether the barrier has a checkpoint artifact, a
 *     track without content at the barrier has none, and its state there is
 *     empty
 */
public record SeekPoint(int segmentOrdinal, long frameOffset, boolean checkpointStored) {

    /** Validates the nonnegative wire coordinates. */
    public SeekPoint {
        if (segmentOrdinal < 0) {
            throw new IllegalArgumentException("segmentOrdinal must not be negative");
        }
        if (frameOffset < 0L) {
            throw new IllegalArgumentException("frameOffset must not be negative");
        }
    }
}
