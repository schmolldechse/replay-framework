package dev.voldechse.replayframework.core.playback.cache;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.SeekPoint;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Thread-safe session-local buffer for decoded immutable packet frames.
 *
 * <p>A decoded segment is kept as it came from the reader: its ordered
 * frames, their times for binary search and their body offsets. Adding or
 * dropping a segment touches one entry, and a query reads only the frames
 * of its time range. Frames without a segment are kept in a small ordered
 * map.</p>
 *
 * <p>The budget counts each frame's payload plus {@link #FRAME_OVERHEAD_BYTES}
 * for the objects that hold it, so the accounted bytes follow the heap the
 * frames really take.</p>
 */
public final class MemoryPacketBuffer {

    /**
     * Heap per frame besides its payload: the frame object, the payload
     * array's header, the list slot and the time and offset entries.
     */
    public static final long FRAME_OVERHEAD_BYTES = 96L;

    private static final Comparator<RawPacketFrame> FRAME_ORDER = Comparator
            .comparingLong(RawPacketFrame::elapsedNanos)
            .thenComparingLong(RawPacketFrame::serverTick)
            .thenComparingInt(RawPacketFrame::sequence);

    private final MemoryBudget budget;
    private final Object lock = new Object();
    private final TreeMap<Integer, Segment> segments = new TreeMap<>();
    private final TreeMap<LooseKey, RawPacketFrame> loose = new TreeMap<>(LooseKey.ORDER);
    private long nextTieBreaker;
    private long accountedBytes;
    private long frameCount;
    private long positionNanos;

    /** Creates an empty buffer with a positive logical memory budget of its own. */
    public MemoryPacketBuffer(long maxBytes) {
        this(new MemoryBudget(maxBytes));
    }

    /**
     * Creates an empty buffer that shares a budget with other buffers.
     *
     * @param budget the memory of the session the buffer belongs to
     */
    public MemoryPacketBuffer(MemoryBudget budget) {
        this.budget = Objects.requireNonNull(budget, "budget");
    }

    /** Adds a batch atomically and evicts the farthest frames when necessary. */
    public void addAll(Collection<RawPacketFrame> newFrames) {
        Objects.requireNonNull(newFrames, "newFrames");
        List<RawPacketFrame> frames = List.copyOf(newFrames);
        for (RawPacketFrame frame : frames) {
            long frameBytes = accountedBytes(frame);
            if (frameBytes > budget.limitBytes()) {
                throw new MemoryBufferCapacityException("decoded frame", budget.limitBytes(), frameBytes);
            }
        }
        synchronized (lock) {
            for (RawPacketFrame frame : frames) {
                loose.put(new LooseKey(frame, nextTieBreaker++), frame);
                accountLocked(accountedBytes(frame));
                frameCount++;
            }
            evictToBudgetLocked(Set.of());
        }
    }

    /**
     * Adds the decoded frames of one segment, replacing an earlier copy of
     * it, and evicts the farthest other segments when necessary.
     *
     * @param segmentOrdinal the segment
     * @param newFrames its frames in order
     * @param frameOffsets the body offset of each frame
     */
    public void addSegment(int segmentOrdinal, List<RawPacketFrame> newFrames, List<Long> frameOffsets) {
        addSegment(segmentOrdinal, newFrames, frameOffsets, Set.of(segmentOrdinal));
    }

    /**
     * Adds the decoded frames of one segment, replacing an earlier copy of
     * it, and evicts the segments farthest from the position until the
     * budget holds. Pinned segments are never evicted; the new segment is
     * evicted like any other when it is not pinned and lies farthest, so a
     * prefetch never pushes out what is played.
     *
     * @param segmentOrdinal the segment
     * @param newFrames its frames in order
     * @param frameOffsets the body offset of each frame
     * @param pinned segments that must stay, such as the one played or one a query waits for
     * @return whether the new segment stayed
     */
    public boolean addSegment(
            int segmentOrdinal, List<RawPacketFrame> newFrames, List<Long> frameOffsets, Set<Integer> pinned) {
        Objects.requireNonNull(pinned, "pinned");
        if (segmentOrdinal < 0) {
            throw new IllegalArgumentException("segmentOrdinal must not be negative");
        }
        Objects.requireNonNull(newFrames, "newFrames");
        Objects.requireNonNull(frameOffsets, "frameOffsets");
        if (newFrames.size() != frameOffsets.size()) {
            throw new IllegalArgumentException("frameOffsets must contain one entry per frame");
        }
        Segment segment = Segment.of(newFrames, frameOffsets);
        if (segment.bytes > budget.limitBytes()) {
            throw new MemoryBufferCapacityException("decoded segment", budget.limitBytes(), segment.bytes);
        }
        synchronized (lock) {
            removeSegmentLocked(segmentOrdinal);
            segments.put(segmentOrdinal, segment);
            accountLocked(segment.bytes);
            frameCount += segment.frames.size();
            evictToBudgetLocked(pinned);
            return segments.containsKey(segmentOrdinal);
        }
    }

    /** Returns an immutable, ordered half-open frame interval. */
    public List<RawPacketFrame> framesBetween(Duration startInclusive, Duration endExclusive) {
        long startNanos = toNanos(startInclusive, "startInclusive");
        long endNanos = toNanos(endExclusive, "endExclusive");
        if (startNanos < 0L || endNanos < startNanos) {
            throw new IllegalArgumentException("invalid frame interval");
        }
        synchronized (lock) {
            List<RawPacketFrame> result = new ArrayList<>();
            for (Segment segment : segments.values()) {
                if (segment.endNanos() < startNanos || segment.startNanos() >= endNanos) {
                    continue;
                }
                result.addAll(segment.between(startNanos, endNanos));
            }
            if (!loose.isEmpty()) {
                result = merge(result, List.copyOf(loose.subMap(
                        LooseKey.lowest(startNanos), true, LooseKey.lowest(endNanos), false).values()));
            }
            return List.copyOf(result);
        }
    }

    /**
     * Returns frames at or after an exclusive checkpoint body offset and
     * before the requested end time.
     */
    public List<RawPacketFrame> framesAfter(SeekPoint checkpoint, Duration endExclusive) {
        Objects.requireNonNull(checkpoint, "checkpoint");
        long endNanos = toNanos(endExclusive, "endExclusive");
        if (endNanos < checkpoint.elapsedNanos()) {
            throw new IllegalArgumentException("endExclusive precedes checkpoint");
        }
        synchronized (lock) {
            List<RawPacketFrame> result = new ArrayList<>();
            for (var entry : segments.tailMap(checkpoint.segmentOrdinal(), true).entrySet()) {
                long fromOffset = entry.getKey() == checkpoint.segmentOrdinal() ? checkpoint.frameOffset() : 0L;
                result.addAll(entry.getValue().after(fromOffset, endNanos));
            }
            result.sort(FRAME_ORDER);
            return List.copyOf(result);
        }
    }

    /** Retains only the requested window and then enforces the memory budget. */
    public void retain(Duration position, Duration behind, Duration ahead) {
        retain(position, behind, ahead, null, Set.of());
    }

    /**
     * Retains complete located segments selected by their owner while applying
     * the time window to frames without a segment location.
     *
     * @return immutable ordinals of all complete segments that remain resident
     */
    public Set<Integer> retainSegments(
            Duration position,
            Duration behind,
            Duration ahead,
            Collection<Integer> retainedSegmentOrdinals) {
        return retainSegments(position, behind, ahead, retainedSegmentOrdinals, Set.of());
    }

    /**
     * Retains complete located segments selected by their owner, and keeps
     * the pinned ones when the budget has to be enforced.
     *
     * @return immutable ordinals of all complete segments that remain resident
     */
    public Set<Integer> retainSegments(
            Duration position,
            Duration behind,
            Duration ahead,
            Collection<Integer> retainedSegmentOrdinals,
            Set<Integer> pinned) {
        Objects.requireNonNull(retainedSegmentOrdinals, "retainedSegmentOrdinals");
        Objects.requireNonNull(pinned, "pinned");
        Set<Integer> retained = Set.copyOf(retainedSegmentOrdinals);
        for (int ordinal : retained) {
            if (ordinal < 0) {
                throw new IllegalArgumentException("retained segment ordinal must not be negative");
            }
        }
        return retain(position, behind, ahead, retained, pinned);
    }

    private Set<Integer> retain(
            Duration position,
            Duration behind,
            Duration ahead,
            Set<Integer> retainedSegmentOrdinals,
            Set<Integer> pinned) {
        long positionValue = toNanos(position, "position");
        long behindValue = toNanos(behind, "behind");
        long aheadValue = toNanos(ahead, "ahead");
        if (positionValue < 0L || behindValue < 0L || aheadValue < 0L) {
            throw new IllegalArgumentException("retention values must not be negative");
        }
        long lowerBound = positionValue > behindValue ? positionValue - behindValue : 0L;
        long upperBound = saturatingAdd(positionValue, aheadValue);

        synchronized (lock) {
            positionNanos = positionValue;
            for (int ordinal : List.copyOf(segments.keySet())) {
                Segment segment = segments.get(ordinal);
                boolean keep = retainedSegmentOrdinals == null
                        ? segment.endNanos() >= lowerBound && segment.startNanos() <= upperBound
                        : retainedSegmentOrdinals.contains(ordinal);
                if (!keep) {
                    removeSegmentLocked(ordinal);
                }
            }
            loose.entrySet().removeIf(entry -> {
                long elapsedNanos = entry.getValue().elapsedNanos();
                if (elapsedNanos >= lowerBound && elapsedNanos <= upperBound) {
                    return false;
                }
                releaseLocked(accountedBytes(entry.getValue()));
                frameCount--;
                return true;
            });
            evictToBudgetLocked(pinned);
            return Set.copyOf(segments.keySet());
        }
    }

    /** Returns the ordinals whose complete decoded frames remain resident. */
    public Set<Integer> residentSegmentOrdinals() {
        synchronized (lock) {
            return Set.copyOf(segments.keySet());
        }
    }

    /** Returns the current immutable time window and logical byte usage. */
    public BufferWindow window() {
        synchronized (lock) {
            long earliest = Long.MAX_VALUE;
            long latest = Long.MIN_VALUE;
            for (Segment segment : segments.values()) {
                if (!segment.frames.isEmpty()) {
                    earliest = Math.min(earliest, segment.startNanos());
                    latest = Math.max(latest, segment.endNanos());
                }
            }
            if (!loose.isEmpty()) {
                earliest = Math.min(earliest, loose.firstKey().elapsedNanos());
                latest = Math.max(latest, loose.lastKey().elapsedNanos());
            }
            if (earliest == Long.MAX_VALUE) {
                return new BufferWindow(Optional.empty(), Optional.empty(), accountedBytes);
            }
            return new BufferWindow(
                    Optional.of(Duration.ofNanos(earliest)), Optional.of(Duration.ofNanos(latest)), accountedBytes);
        }
    }

    /** Returns the number of frames currently held. */
    public int frameCount() {
        synchronized (lock) {
            return (int) Math.min(Integer.MAX_VALUE, frameCount);
        }
    }

    /** Returns the logical memory budget, shared with the other buffers of the session. */
    public long maxBytes() {
        return budget.limitBytes();
    }

    /** Returns the logical decoded payload and record bytes currently held. */
    public long accountedBytes() {
        synchronized (lock) {
            return accountedBytes;
        }
    }

    /** Removes all frames and resets the logical byte counter. */
    public void clear() {
        synchronized (lock) {
            segments.clear();
            loose.clear();
            budget.release(accountedBytes);
            accountedBytes = 0L;
            frameCount = 0L;
        }
    }

    /**
     * Drops the segments (or loose frames) farthest from the position until
     * the budget holds. Pinned segments stay; when only they are left, the
     * budget is exceeded rather than playback broken.
     */
    private void evictToBudgetLocked(Set<Integer> pinned) {
        while (budget.exceeded()) {
            Integer victimSegment = null;
            long victimDistance = -1L;
            boolean victimBehind = false;
            for (var entry : segments.entrySet()) {
                if (pinned.contains(entry.getKey()) || entry.getValue().frames.isEmpty()) {
                    continue;
                }
                Segment segment = entry.getValue();
                long startDistance = distance(segment.startNanos(), positionNanos);
                long endDistance = distance(segment.endNanos(), positionNanos);
                long farthest = Math.max(startDistance, endDistance);
                boolean behind = (startDistance >= endDistance ? segment.startNanos() : segment.endNanos())
                        < positionNanos;
                if (farthest > victimDistance || (farthest == victimDistance && behind && !victimBehind)) {
                    victimSegment = entry.getKey();
                    victimDistance = farthest;
                    victimBehind = behind;
                }
            }
            LooseKey victimFrame = null;
            if (!loose.isEmpty()) {
                LooseKey first = loose.firstKey();
                LooseKey last = loose.lastKey();
                victimFrame = distance(first.elapsedNanos(), positionNanos)
                        >= distance(last.elapsedNanos(), positionNanos) ? first : last;
                long frameDistance = distance(victimFrame.elapsedNanos(), positionNanos);
                if (victimSegment != null && frameDistance <= victimDistance) {
                    victimFrame = null;
                }
            }
            if (victimFrame != null) {
                RawPacketFrame removed = loose.remove(victimFrame);
                releaseLocked(accountedBytes(removed));
                frameCount--;
            } else if (victimSegment != null) {
                removeSegmentLocked(victimSegment);
            } else {
                return;
            }
        }
    }

    private void accountLocked(long bytes) {
        accountedBytes = addExact(accountedBytes, bytes);
        budget.add(bytes);
    }

    private void releaseLocked(long bytes) {
        accountedBytes = subtractExact(accountedBytes, bytes);
        budget.release(bytes);
    }

    private void removeSegmentLocked(int segmentOrdinal) {
        Segment removed = segments.remove(segmentOrdinal);
        if (removed != null) {
            releaseLocked(removed.bytes);
            frameCount -= removed.frames.size();
        }
    }

    private static List<RawPacketFrame> merge(List<RawPacketFrame> left, List<RawPacketFrame> right) {
        List<RawPacketFrame> merged = new ArrayList<>(left.size() + right.size());
        int leftIndex = 0;
        int rightIndex = 0;
        while (leftIndex < left.size() && rightIndex < right.size()) {
            if (FRAME_ORDER.compare(right.get(rightIndex), left.get(leftIndex)) < 0) {
                merged.add(right.get(rightIndex++));
            } else {
                merged.add(left.get(leftIndex++));
            }
        }
        merged.addAll(left.subList(leftIndex, left.size()));
        merged.addAll(right.subList(rightIndex, right.size()));
        return merged;
    }

    private static long accountedBytes(RawPacketFrame frame) {
        return addExact(FRAME_OVERHEAD_BYTES, Objects.requireNonNull(frame, "frame").payload().length());
    }

    private static long toNanos(Duration value, String name) {
        Objects.requireNonNull(value, name);
        try {
            return value.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(name + " exceeds nanosecond range", exception);
        }
    }

    private static long saturatingAdd(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }

    private static long distance(long left, long right) {
        return left >= right ? left - right : right - left;
    }

    private static long addExact(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException exception) {
            throw new MemoryBufferCapacityException(Long.MAX_VALUE, right, exception);
        }
    }

    private static long subtractExact(long left, long right) {
        try {
            return Math.subtractExact(left, right);
        } catch (ArithmeticException exception) {
            throw new IllegalStateException("memory buffer byte counter underflow", exception);
        }
    }

    /** Immutable description of the currently retained frame interval. */
    public record BufferWindow(
            Optional<Duration> earliest,
            Optional<Duration> latest,
            long accountedBytes) {

        /** Validates the immutable window snapshot. */
        public BufferWindow {
            Objects.requireNonNull(earliest, "earliest");
            Objects.requireNonNull(latest, "latest");
            if (accountedBytes < 0L) {
                throw new IllegalArgumentException("accountedBytes must not be negative");
            }
            if (earliest.isEmpty() != latest.isEmpty()) {
                throw new IllegalArgumentException("window endpoints must be both present or empty");
            }
            if (earliest.isPresent()
                    && earliest.get().compareTo(latest.orElseThrow()) > 0) {
                throw new IllegalArgumentException("earliest must not exceed latest");
            }
        }
    }

    /** Signals that one decoded frame cannot fit the configured memory budget. */
    public static final class MemoryBufferCapacityException extends IllegalStateException {
        private MemoryBufferCapacityException(
                String subject,
                long maxBytes,
                long requestedBytes) {
            super(subject + " exceeds memory budget: max=" + maxBytes
                    + ", requested=" + requestedBytes);
        }

        private MemoryBufferCapacityException(long maxBytes, long requestedBytes, Throwable cause) {
            super("memory buffer byte accounting overflow: max=" + maxBytes
                    + ", requested=" + requestedBytes, cause);
        }
    }

    /**
     * The frames of one decoded segment, ordered as the reader returned
     * them, with their times for binary search and their body offsets.
     */
    private static final class Segment {
        private final List<RawPacketFrame> frames;
        private final long[] times;
        private final long[] offsets;
        private final long bytes;

        private Segment(List<RawPacketFrame> frames, long[] times, long[] offsets, long bytes) {
            this.frames = frames;
            this.times = times;
            this.offsets = offsets;
            this.bytes = bytes;
        }

        static Segment of(List<RawPacketFrame> frames, List<Long> frameOffsets) {
            List<RawPacketFrame> ordered = List.copyOf(frames);
            long[] times = new long[ordered.size()];
            long[] offsets = new long[ordered.size()];
            long bytes = 0L;
            for (int index = 0; index < ordered.size(); index++) {
                RawPacketFrame frame = ordered.get(index);
                if (index > 0 && FRAME_ORDER.compare(frame, ordered.get(index - 1)) < 0) {
                    throw new IllegalArgumentException("segment frames must be ordered");
                }
                times[index] = frame.elapsedNanos();
                offsets[index] = Objects.requireNonNull(frameOffsets.get(index), "frameOffsets contains null");
                bytes = addExact(bytes, accountedBytes(frame));
            }
            return new Segment(ordered, times, offsets, bytes);
        }

        long startNanos() {
            return times.length == 0 ? Long.MAX_VALUE : times[0];
        }

        long endNanos() {
            return times.length == 0 ? Long.MIN_VALUE : times[times.length - 1];
        }

        List<RawPacketFrame> between(long startNanos, long endNanos) {
            return frames.subList(firstAtOrAfter(startNanos), firstAtOrAfter(endNanos));
        }

        List<RawPacketFrame> after(long fromOffset, long endNanos) {
            int from = 0;
            while (from < offsets.length && offsets[from] < fromOffset) {
                from++;
            }
            int to = firstAtOrAfter(endNanos);
            return from >= to ? List.of() : frames.subList(from, to);
        }

        /** The index of the first frame at or after the time. */
        private int firstAtOrAfter(long nanos) {
            int low = 0;
            int high = times.length;
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (times[middle] < nanos) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low;
        }
    }

    /** Orders frames without a segment; the tie breaker keeps equal frames apart. */
    private record LooseKey(long elapsedNanos, long serverTick, int sequence, long tieBreaker) {

        private static final Comparator<LooseKey> ORDER = Comparator
                .comparingLong(LooseKey::elapsedNanos)
                .thenComparingLong(LooseKey::serverTick)
                .thenComparingInt(LooseKey::sequence)
                .thenComparingLong(LooseKey::tieBreaker);

        LooseKey(RawPacketFrame frame, long tieBreaker) {
            this(frame.elapsedNanos(), frame.serverTick(), frame.sequence(), tieBreaker);
        }

        /** A key before every frame at the time. */
        static LooseKey lowest(long elapsedNanos) {
            return new LooseKey(elapsedNanos, Long.MIN_VALUE, Integer.MIN_VALUE, Long.MIN_VALUE);
        }
    }
}
