package dev.voldechse.replayframework.adapter.capture;

/**
 * A point in the order in which a recording captures things. Points are
 * allocated by one source and never repeat, so they order events and
 * checkpoint windows against each other.
 *
 * @param captureTimeNanos monotonic capture time; it may be negative, as
 *                         {@link System#nanoTime()} permits
 * @param serverTick the server tick
 * @param sequence the position within the server tick
 */
public record CapturePoint(long captureTimeNanos, long serverTick, int sequence)
        implements Comparable<CapturePoint> {

    public CapturePoint {
        if (serverTick < 0L) {
            throw new IllegalArgumentException("serverTick must not be negative");
        }
        if (sequence < 0) {
            throw new IllegalArgumentException("sequence must not be negative");
        }
    }

    @Override
    public int compareTo(CapturePoint other) {
        int byTime = Long.compare(captureTimeNanos, other.captureTimeNanos);
        if (byTime != 0) {
            return byTime;
        }
        int byTick = Long.compare(serverTick, other.serverTick);
        return byTick != 0 ? byTick : Integer.compare(sequence, other.sequence);
    }
}
