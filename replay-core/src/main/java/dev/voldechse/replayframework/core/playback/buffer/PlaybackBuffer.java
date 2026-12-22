package dev.voldechse.replayframework.core.playback.buffer;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.async.Owner;
import dev.voldechse.replayframework.core.playback.buffer.SegmentSource.LoadedSegment;
import dev.voldechse.replayframework.core.playback.cache.MemoryBudget;
import dev.voldechse.replayframework.core.playback.cache.MemoryPacketBuffer;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.core.playback.cache.SegmentFrames;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionException;

/**
 * What a playback holds of one track in memory: the segments around its
 * position. It belongs to the thread of the playback and never blocks it;
 * segments are read elsewhere and come back to it.
 *
 * <p>A segment that cannot be read is no failure before the playback needs
 * it.</p>
 */
public final class PlaybackBuffer implements AutoCloseable {

    private final int track;
    private final List<SegmentRef> segments;
    private final SegmentSource source;
    private final long durationNanos;
    private final PlaybackBufferOptions options;
    private final Owner owner;
    private final PlaybackObserver observer;
    private final MemoryPacketBuffer memory;
    /** What to load next, the most urgent first. */
    private final Deque<SegmentRef> wanted = new ArrayDeque<>();
    private final Set<Integer> loading = new HashSet<>();
    private final Map<Integer, Throwable> unreadable = new HashMap<>();
    /** Loaded, but pushed out by nearer ones; they wait until memory is free. */
    private final Set<Integer> dropped = new HashSet<>();
    private long positionNanos;
    /** The earliest time the playback still needs frames of; before the position while it catches up. */
    private long neededFromNanos;
    /** What was covered around the last position asked for; none after a change. */
    private BufferWindow window;
    private boolean closed;
    /** For the measurements, which other threads read. */
    private volatile PlaybackObserver.Residency residency;

    /**
     * @param track the ID of the track
     * @param segments its segments in order of time
     * @param source reads them
     * @param durationNanos the duration of the replay
     * @param options the buffer options of the session
     * @param shared what the buffers of one session share
     * @param owner the thread of the playback
     */
    public PlaybackBuffer(
            int track,
            List<SegmentRef> segments,
            SegmentSource source,
            long durationNanos,
            PlaybackBufferOptions options,
            Shared shared,
            Owner owner) {
        this.track = track;
        this.segments = List.copyOf(segments);
        this.source = Objects.requireNonNull(source, "source");
        this.durationNanos = durationNanos;
        this.options = Objects.requireNonNull(options, "options");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.observer = shared.observer();
        this.memory = new MemoryPacketBuffer(shared.memory());
        changed();
        observer.bufferOpened(() -> residency);
    }

    /** Moves the window to a position: drops what lies outside it and has what it lacks loaded. */
    public void move(long positionNanos, PlaybackSpeed speed) {
        this.positionNanos = positionNanos;
        this.neededFromNanos = positionNanos;
        Set<Integer> before = memory.segments().keySet();
        Set<Integer> pinned = pinned();
        Set<Integer> kept = new HashSet<>(pinned);
        long from = Math.max(0L, positionNanos - options.retainBehind().toNanos());
        long to = PrefetchPlanner.saturatingAdd(positionNanos, PrefetchPlanner.preloadNanos(options, speed));
        for (int index = 0; index < segments.size(); index++) {
            if (coveredTo(index) >= from && coveredFrom(index) <= to) {
                kept.add(segments.get(index).ordinal());
            }
        }
        memory.retain(positionNanos, kept, pinned);
        if (reportDropped(before)) {
            dropped.clear();
        }
        // What could not be read is tried again before it is needed.
        unreadable.keySet().retainAll(pinned);
        wanted.clear();
        for (SegmentRef segment : PrefetchPlanner.plan(positionNanos, speed, segments, options)) {
            if (!dropped.contains(segment.ordinal()) || pinned.contains(segment.ordinal())) {
                wanted.add(segment);
            }
        }
        loadNext();
    }

    /**
     * Whether every frame from a time on and before another is in memory. What
     * is missing is loaded before anything else.
     *
     * @throws CompletionException when something in between cannot be read
     */
    public boolean holds(long startNanos, long endNanos) {
        neededFromNanos = Math.min(startNanos, positionNanos);
        boolean complete = true;
        List<SegmentRef> missing = new ArrayList<>();
        for (int index = firstEndingAtOrAfter(startNanos);
                index < segments.size() && segments.get(index).startNanos() < endNanos;
                index++) {
            SegmentRef segment = segments.get(index);
            if (memory.holds(segment.ordinal())) {
                continue;
            }
            Throwable failure = unreadable.get(segment.ordinal());
            if (failure != null) {
                throw new CompletionException(failure);
            }
            complete = false;
            if (!loading.contains(segment.ordinal())) {
                missing.add(segment);
            }
        }
        for (SegmentRef segment : missing.reversed()) {
            wanted.remove(segment);
            wanted.addFirst(segment);
        }
        loadNext();
        return complete;
    }

    /** The frames in memory from a time on and before another. */
    public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
        return memory.framesBetween(startNanos, endNanos);
    }

    /**
     * How much around a position is in memory. Time without frames belongs to
     * the segment before it, so quiet stretches count as covered.
     */
    public BufferWindow window(long positionNanos) {
        if (window == null || !window.contains(positionNanos)) {
            window = covered(positionNanos);
        }
        return window;
    }

    /** The segments in memory, for reading that must not load them again. */
    public Map<Integer, SegmentFrames> held() {
        return memory.segments();
    }

    /** Takes a segment into memory. */
    public void add(LoadedSegment loaded) {
        int ordinal = loaded.segment().ordinal();
        if (closed || memory.holds(ordinal)) {
            return;
        }
        long started = System.nanoTime();
        Set<Integer> before = memory.segments().keySet();
        if (memory.add(ordinal, loaded.frames(), pinned())) {
            dropped.remove(ordinal);
        } else {
            dropped.add(ordinal);
        }
        reportDropped(before);
        changed();
        observer.segmentLoaded(new PlaybackObserver.SegmentLoad(
                track, ordinal, loaded.fetched(), loaded.cacheNanos(), loaded.decodeNanos(),
                System.nanoTime() - started, loaded.frames().count(), loaded.segment().artifact().sizeBytes()));
    }

    /** Drops everything; what is still being loaded is ignored when it arrives. */
    @Override
    public void close() {
        closed = true;
        wanted.clear();
        memory.clear();
        residency = PlaybackObserver.Residency.EMPTY;
    }

    private void loadNext() {
        while (loading.size() < options.maxParallelFetches() && !wanted.isEmpty()) {
            SegmentRef next = wanted.removeFirst();
            int ordinal = next.ordinal();
            if (memory.holds(ordinal) || unreadable.containsKey(ordinal) || !loading.add(ordinal)) {
                continue;
            }
            owner.elsewhere(() -> source.read(next), (loaded, failure) -> {
                loading.remove(ordinal);
                if (closed) {
                    return;
                }
                try {
                    if (failure == null) {
                        add(loaded);
                    } else {
                        unreadable.put(ordinal, failure);
                    }
                } catch (MemoryPacketBuffer.MemoryBufferCapacityException tooLarge) {
                    unreadable.put(ordinal, tooLarge);
                }
                loadNext();
            });
        }
    }

    private void changed() {
        window = null;
        residency = new PlaybackObserver.Residency(
                memory.segments().size(), memory.frameCount(), memory.accountedBytes(), memory.maxBytes());
    }

    /** Reports the segments that are no longer in memory; returns whether there are any. */
    private boolean reportDropped(Set<Integer> before) {
        boolean any = false;
        for (int ordinal : before) {
            if (!memory.holds(ordinal)) {
                observer.segmentEvicted(track, ordinal);
                any = true;
            }
        }
        if (any) {
            changed();
        }
        return any;
    }

    /** The segments from what is needed next to the least the playback resumes with; they are never dropped. */
    private Set<Integer> pinned() {
        long to = PrefetchPlanner.saturatingAdd(positionNanos, options.minimumResumeBuffer().toNanos());
        Set<Integer> pinned = new HashSet<>();
        for (int index = 0; index < segments.size(); index++) {
            if (coveredTo(index) >= neededFromNanos && coveredFrom(index) <= to) {
                pinned.add(segments.get(index).ordinal());
            }
        }
        return pinned;
    }

    private BufferWindow covered(long positionNanos) {
        if (segments.isEmpty()) {
            // A track without segments holds only checkpoints; nothing is missing.
            return new BufferWindow(0L, durationNanos);
        }
        int first = -1;
        for (int index = 0; index < segments.size() && first < 0; index++) {
            if (memory.holds(segments.get(index).ordinal())
                    && coveredFrom(index) <= positionNanos && coveredTo(index) >= positionNanos) {
                first = index;
            }
        }
        if (first < 0) {
            return new BufferWindow(positionNanos, positionNanos);
        }
        int last = first;
        while (first > 0 && memory.holds(segments.get(first - 1).ordinal())
                && coveredTo(first - 1) >= coveredFrom(first)) {
            first--;
        }
        while (last < segments.size() - 1 && memory.holds(segments.get(last + 1).ordinal())
                && coveredFrom(last + 1) <= coveredTo(last)) {
            last++;
        }
        return new BufferWindow(coveredFrom(first), coveredTo(last));
    }

    /** A playing replay asks for the next frames a thousand times a second, so they are not searched from the start. */
    private int firstEndingAtOrAfter(long nanos) {
        int low = 0;
        int high = segments.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (segments.get(middle).endNanos() < nanos) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    private long coveredFrom(int index) {
        return index == 0 ? 0L : segments.get(index).startNanos();
    }

    private long coveredTo(int index) {
        return index == segments.size() - 1
                ? durationNanos
                : Math.max(segments.get(index).endNanos(), segments.get(index + 1).startNanos());
    }

    /**
     * What the buffers of one session share: its measurements and its
     * memory budget.
     *
     * @param observer the session's measurements
     * @param memory the session's memory budget
     */
    public record Shared(PlaybackObserver observer, MemoryBudget memory) {

        /** Validates both parts. */
        public Shared {
            Objects.requireNonNull(observer, "observer");
            Objects.requireNonNull(memory, "memory");
        }
    }
}
