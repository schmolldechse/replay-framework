package dev.voldechse.replayframework.format.index;

/**
 * Where playback of a track resumes after one checkpoint barrier: the
 * barrier's checkpoint and the first frame after it.
 *
 * <p>A track has one seek point per barrier of the recording, and the point's
 * checkpoint ordinal is its position in the index. The checkpoint itself is a
 * separate artifact that exists only when the track had content at the
 * barrier.</p>
 *
 * @param elapsedNanos replay time of the barrier in nanoseconds
 * @param checkpointOrdinal ordinal of the barrier
 * @param segmentOrdinal segment containing the first frame after the barrier
 * @param frameOffset offset of that frame in the uncompressed segment body
 * @param checkpointStored whether the barrier has a checkpoint artifact; a
 *     track without content at the barrier has none, and its state there is
 *     empty
 */
public record SeekPoint(
        long elapsedNanos,
        int checkpointOrdinal,
        int segmentOrdinal,
        long frameOffset,
        boolean checkpointStored) {

    /** Validates the nonnegative wire coordinates. */
    public SeekPoint {
        if (elapsedNanos < 0L) {
            throw new IllegalArgumentException("elapsedNanos must not be negative");
        }
        if (checkpointOrdinal < 0) {
            throw new IllegalArgumentException("checkpointOrdinal must not be negative");
        }
        if (segmentOrdinal < 0) {
            throw new IllegalArgumentException("segmentOrdinal must not be negative");
        }
        if (frameOffset < 0L) {
            throw new IllegalArgumentException("frameOffset must not be negative");
        }
    }
}
