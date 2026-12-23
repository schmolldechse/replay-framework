package dev.voldechse.replayframework.core.playback.buffer;

import dev.voldechse.replayframework.core.reading.track.SegmentFrames;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * The decoded segments of one track, held within the memory budget of the
 * playback. A segment is held as a whole or not at all: adding or dropping
 * one touches one entry, and a query reads only the frames of its range.
 *
 * <p>It belongs to the thread of its playback; only the budget is shared.</p>
 */
public final class MemoryPacketBuffer {

    private final MemoryBudget budget;
    private final TreeMap<Integer, SegmentFrames> segments = new TreeMap<>();
    private long positionNanos;
    private long accountedBytes;
    private long frameCount;

    /**
     * @param budget the memory of the session the buffer belongs to
     */
    public MemoryPacketBuffer(MemoryBudget budget) {
        this.budget = Objects.requireNonNull(budget, "budget");
    }

    /**
     * Adds a segment and drops the segments farthest from the position until
     * the budget holds. Pinned segments are never dropped; the new one is
     * dropped like any other when it is not pinned and lies farthest, so a
     * prefetch never pushes out what is played.
     *
     * @param ordinal the segment
     * @param segment its frames
     * @param pinned segments that must stay, such as the one that is played
     * @return whether the new segment stayed
     */
    public boolean add(int ordinal, SegmentFrames segment, Set<Integer> pinned) {
        if (segment.bytes() > budget.limitBytes()) {
            throw new MemoryBufferCapacityException(budget.limitBytes(), segment.bytes());
        }
        remove(ordinal);
        segments.put(ordinal, segment);
        budget.add(segment.bytes());
        accountedBytes += segment.bytes();
        frameCount += segment.count();
        dropToBudget(pinned);
        return segments.containsKey(ordinal);
    }

    /**
     * Drops every segment that is not listed, then what the budget does not
     * allow.
     *
     * @param positionNanos the position the farthest segments are dropped from
     * @param kept the segments to keep
     * @param pinned those of them that must stay
     */
    public void retain(long positionNanos, Set<Integer> kept, Set<Integer> pinned) {
        this.positionNanos = positionNanos;
        for (int ordinal : List.copyOf(segments.keySet())) {
            if (!kept.contains(ordinal)) {
                remove(ordinal);
            }
        }
        dropToBudget(pinned);
    }

    /** The frames from a time on and before another, in capture order. */
    public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
        List<RawPacketFrame> result = new ArrayList<>();
        for (SegmentFrames segment : segments.values()) {
            if (segment.endNanos() >= startNanos && segment.startNanos() < endNanos) {
                result.addAll(segment.between(startNanos, endNanos));
            }
        }
        return result;
    }

    /** Whether a segment is held. */
    public boolean holds(int ordinal) {
        return segments.containsKey(ordinal);
    }

    /** The segments held now. */
    public Map<Integer, SegmentFrames> segments() {
        return Map.copyOf(segments);
    }

    /** How many frames are held. */
    public long frameCount() {
        return frameCount;
    }

    /** The heap they take. */
    public long accountedBytes() {
        return accountedBytes;
    }

    /** The memory budget, shared with the other buffers of the session. */
    public long maxBytes() {
        return budget.limitBytes();
    }

    /** Drops everything. */
    public void clear() {
        List.copyOf(segments.keySet()).forEach(this::remove);
    }

    /** When only pinned segments are left, the budget is exceeded rather than the playback broken. */
    private void dropToBudget(Set<Integer> pinned) {
        while (budget.exceeded()) {
            Integer farthest = null;
            long farthestDistance = -1L;
            boolean farthestBehind = false;
            for (Map.Entry<Integer, SegmentFrames> entry : segments.entrySet()) {
                SegmentFrames segment = entry.getValue();
                if (pinned.contains(entry.getKey()) || segment.count() == 0) {
                    continue;
                }
                long toStart = Math.abs(segment.startNanos() - positionNanos);
                long toEnd = Math.abs(segment.endNanos() - positionNanos);
                long distance = Math.max(toStart, toEnd);
                boolean behind = (toStart >= toEnd ? segment.startNanos() : segment.endNanos()) < positionNanos;
                if (distance > farthestDistance || distance == farthestDistance && behind && !farthestBehind) {
                    farthest = entry.getKey();
                    farthestDistance = distance;
                    farthestBehind = behind;
                }
            }
            if (farthest == null) {
                return;
            }
            remove(farthest);
        }
    }

    private void remove(int ordinal) {
        SegmentFrames removed = segments.remove(ordinal);
        if (removed != null) {
            budget.release(removed.bytes());
            accountedBytes -= removed.bytes();
            frameCount -= removed.count();
        }
    }

    /** Signals that one segment alone is larger than the memory budget. */
    public static final class MemoryBufferCapacityException extends IllegalStateException {
        private MemoryBufferCapacityException(long maxBytes, long requestedBytes) {
            super("decoded segment exceeds memory budget: max=" + maxBytes + ", requested=" + requestedBytes);
        }
    }
}
