package dev.voldechse.replayframework.core.playback.buffer;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.playback.cache.CacheEntryLease;
import dev.voldechse.replayframework.core.playback.cache.MemoryBudget;
import dev.voldechse.replayframework.core.playback.cache.MemoryPacketBuffer;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackSpec;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Session-local asynchronous facade over segment cache, decode and memory retention. */
public final class PlaybackBuffer implements AutoCloseable {

    private final ReplayArtifactReader.VerifiedReplay replay;
    private final List<SegmentCache.SegmentRef> segments;
    private final TrackSpec track;
    private final SegmentCache segmentCache;
    private final ReplaySegmentReader segmentReader;
    private final PlaybackBufferOptions options;
    private final Executor ioExecutor;
    private final MemoryPacketBuffer memoryBuffer;
    private final PrefetchPlanner planner = new PrefetchPlanner();
    private final Object stateLock = new Object();
    private final Map<Integer, CompletionStage<Void>> loadingSegments = new HashMap<>();
    private final Set<Integer> loadedSegments = new HashSet<>();
    private final Map<Integer, Long> loadedDiskBytes = new HashMap<>();
    private final AtomicLong generation = new AtomicLong();
    private final PlaybackObserver observer;
    /** Segments a query waits for, with the number of queries waiting. */
    private final Map<Integer, Integer> pinnedByQueries = new HashMap<>();
    /** Prefetched segments that did not fit; loaded again once memory is freed. */
    private final Set<Integer> dropped = new HashSet<>();
    private long positionNanos;
    private boolean closed;

    /**
     * Creates one independent decoded buffer for a verified replay.
     *
     * @param replay verified replay manifest
     * @param segments ordered segment references of one track; may be empty
     * @param track the track the segments belong to
     * @param artifactReader retained for the cache boundary
     * @param segmentCache shared verified segment cache
     * @param segmentReader strict segment decoder
     * @param options session buffer options
     * @param ioExecutor executor for fetch, file and decode work
     */
    public PlaybackBuffer(
            ReplayArtifactReader.VerifiedReplay replay,
            List<SegmentCache.SegmentRef> segments,
            TrackSpec track,
            ReplayArtifactReader artifactReader,
            SegmentCache segmentCache,
            ReplaySegmentReader segmentReader,
            PlaybackBufferOptions options,
            Executor ioExecutor) {
        this(replay, segments, track, artifactReader, segmentCache, segmentReader, options, ioExecutor,
                Shared.standalone(options));
    }

    /**
     * Creates one decoded buffer of a session: it reports to the session's
     * measurements and shares the session's memory budget.
     *
     * @param shared what the buffers of one session share
     */
    public PlaybackBuffer(
            ReplayArtifactReader.VerifiedReplay replay,
            List<SegmentCache.SegmentRef> segments,
            TrackSpec track,
            ReplayArtifactReader artifactReader,
            SegmentCache segmentCache,
            ReplaySegmentReader segmentReader,
            PlaybackBufferOptions options,
            Executor ioExecutor,
            Shared shared) {
        Objects.requireNonNull(shared, "shared");
        this.replay = Objects.requireNonNull(replay, "replay");
        Objects.requireNonNull(artifactReader, "artifactReader");
        this.segments = validateSegments(segments);
        this.track = Objects.requireNonNull(track, "track");
        this.segmentCache = Objects.requireNonNull(segmentCache, "segmentCache");
        this.segmentReader = Objects.requireNonNull(segmentReader, "segmentReader");
        this.options = Objects.requireNonNull(options, "options");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.memoryBuffer = new MemoryPacketBuffer(shared.memory());
        this.observer = shared.observer();
        observer.bufferOpened(this::residency);
    }

    /** Returns what the buffer holds in memory; empty once it is closed. */
    public PlaybackObserver.Residency residency() {
        synchronized (stateLock) {
            if (closed) {
                return PlaybackObserver.Residency.EMPTY;
            }
        }
        return new PlaybackObserver.Residency(
                memoryBuffer.residentSegmentOrdinals().size(),
                memoryBuffer.frameCount(),
                memoryBuffer.accountedBytes(),
                memoryBuffer.maxBytes());
    }

    /**
     * Ensures the requested position has a direction-appropriate buffer window.
     *
     * @param position requested timeline position
     * @param speed requested playback speed
     * @param direction movement direction
     * @return completion carrying current buffer progress
     */
    public CompletionStage<BufferProgress> ensureAvailable(
            Duration position,
            PlaybackSpeed speed,
            PrefetchPlanner.Direction direction) {
        try {
            long positionNanos = validatePosition(position);
            Objects.requireNonNull(speed, "speed");
            Objects.requireNonNull(direction, "direction");
            ensureOpen();
            PrefetchPlanner.Plan plan = planner.plan(
                    position,
                    Duration.ofNanos(replay.manifest().durationNanos()),
                    speed,
                    direction,
                    segments,
                    options);
            long requestGeneration = generation.get();
            List<SegmentCache.SegmentRef> wanted;
            synchronized (stateLock) {
                this.positionNanos = positionNanos;
                Set<Integer> pinned = pinnedLocked();
                wanted = plan.segments().stream()
                        .filter(segment -> !dropped.contains(segment.ordinal()) || pinned.contains(segment.ordinal()))
                        .toList();
            }
            return loadSegments(wanted, requestGeneration)
                    .thenApplyAsync(ignored -> {
                        ensureGeneration(requestGeneration);
                        retainSegmentWindow(position, speed);
                        return progress(Duration.ofNanos(positionNanos));
                    }, ioExecutor);
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    /**
     * Returns all decoded frames in the half-open interval, loading overlapping segments first.
     *
     * @param startInclusive inclusive frame time
     * @param endExclusive exclusive frame time
     * @return immutable ordered frames
     */
    public CompletionStage<List<RawPacketFrame>> framesBetween(
            Duration startInclusive,
            Duration endExclusive) {
        try {
            long startNanos = toNanos(startInclusive, "startInclusive");
            long endNanos = toNanos(endExclusive, "endExclusive");
            long durationNanos = replay.manifest().durationNanos();
            // The exclusive end may lie just after the last frame time, so a
            // seek to the very end includes the frames at the end.
            long maximumEnd = durationNanos == Long.MAX_VALUE ? Long.MAX_VALUE : durationNanos + 1L;
            if (startNanos < 0L || endNanos < startNanos || endNanos > maximumEnd) {
                throw new IllegalArgumentException("frame interval is outside replay duration");
            }
            ensureOpen();
            if (startNanos == endNanos) {
                return CompletableFuture.completedFuture(List.of());
            }
            List<SegmentCache.SegmentRef> required = segments.stream()
                    .filter(segment -> segment.endNanos() >= startNanos
                            && segment.startNanos() < endNanos)
                    .toList();
            if (areLoaded(required)) {
                return CompletableFuture.completedFuture(
                        memoryBuffer.framesBetween(startInclusive, endExclusive));
            }
            long requestGeneration = generation.get();
            pin(required);
            return loadSegments(required, requestGeneration)
                    .thenApplyAsync(ignored -> {
                        ensureGeneration(requestGeneration);
                        return memoryBuffer.framesBetween(startInclusive, endExclusive);
                    }, ioExecutor)
                    .whenComplete((ignored, failure) -> unpin(required));
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    /**
     * Returns the frames that follow a barrier, up to a time.
     *
     * @param point where the track resumes after the barrier
     * @param barrierNanos the time of the barrier
     * @param endExclusive exclusive frame time
     */
    public CompletionStage<List<RawPacketFrame>> framesAfter(
            SeekPoint point,
            long barrierNanos,
            Duration endExclusive) {
        try {
            Objects.requireNonNull(point, "point");
            long endNanos = toNanos(endExclusive, "endExclusive");
            long maximumEnd = replay.manifest().durationNanos() == Long.MAX_VALUE
                    ? Long.MAX_VALUE
                    : replay.manifest().durationNanos() + 1L;
            if (endNanos < barrierNanos
                    || endNanos > maximumEnd) {
                throw new IllegalArgumentException("interval after the barrier is outside replay duration");
            }
            ensureOpen();
            if (endNanos == barrierNanos) {
                return CompletableFuture.completedFuture(List.of());
            }
            List<SegmentCache.SegmentRef> required = segments.stream()
                    .filter(segment -> segment.ordinal() >= point.segmentOrdinal())
                    .filter(segment -> segment.startNanos() < endNanos)
                    .toList();
            if (areLoaded(required)) {
                return CompletableFuture.completedFuture(
                        memoryBuffer.framesAfter(point, endExclusive));
            }
            long requestGeneration = generation.get();
            pin(required);
            return loadSegments(required, requestGeneration)
                    .thenApplyAsync(ignored -> {
                        ensureGeneration(requestGeneration);
                        return memoryBuffer.framesAfter(point, endExclusive);
                    }, ioExecutor)
                    .whenComplete((ignored, failure) -> unpin(required));
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    /** Returns progress relative to a session timeline position. */
    public BufferProgress progress(Duration position) {
        long positionNanos = validatePosition(position);
        MemoryPacketBuffer.BufferWindow window = memoryBuffer.window();
        LoadedCoverage coverage = loadedCoverage(positionNanos);
        long behindNanos = positionNanos - coverage.startNanos();
        long aheadNanos = coverage.endNanos() - positionNanos;
        long diskBytes;
        synchronized (stateLock) {
            diskBytes = loadedDiskBytes.values().stream()
                    .mapToLong(Long::longValue)
                    .sum();
        }
        Duration minimum = options.minimumResumeBuffer();
        long minimumNanos = toNanos(minimum, "minimumResumeBuffer");
        long remainingNanos = replay.manifest().durationNanos() - positionNanos;
        long requiredAheadNanos = Math.min(minimumNanos, remainingNanos);
        return new BufferProgress(
                Duration.ofNanos(behindNanos),
                Duration.ofNanos(aheadNanos),
                window.accountedBytes(),
                diskBytes,
                aheadNanos >= requiredAheadNanos);
    }

    /** Clears decoded frames and forgets all segment generations. */
    public void clear() {
        synchronized (stateLock) {
            generation.incrementAndGet();
            loadedSegments.clear();
            loadedDiskBytes.clear();
            loadingSegments.clear();
            dropped.clear();
        }
        memoryBuffer.clear();
    }

    /** Stops new requests and clears the session-local decoded state. */
    @Override
    public void close() {
        synchronized (stateLock) {
            if (closed) {
                return;
            }
            closed = true;
        }
        clear();
    }

    private CompletionStage<Void> loadSegments(
            List<SegmentCache.SegmentRef> requested,
            long requestGeneration) {
        if (requested.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        AtomicInteger next = new AtomicInteger();
        int workerCount = Math.min(options.maxParallelFetches(), requested.size());
        List<CompletionStage<Void>> workers = new ArrayList<>(workerCount);
        for (int index = 0; index < workerCount; index++) {
            workers.add(loadWorker(requested, requestGeneration, next));
        }
        CompletableFuture<?>[] futures = workers.stream()
                .map(CompletionStage::toCompletableFuture)
                .toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(futures);
    }

    private CompletionStage<Void> loadWorker(
            List<SegmentCache.SegmentRef> requested,
            long requestGeneration,
            AtomicInteger next) {
        int index = next.getAndIncrement();
        if (index >= requested.size()) {
            return CompletableFuture.completedFuture(null);
        }
        return loadSegment(requested.get(index), requestGeneration)
                .thenCompose(ignored -> loadWorker(requested, requestGeneration, next));
    }

    private CompletionStage<Void> loadSegment(
            SegmentCache.SegmentRef segment,
            long requestGeneration) {
        synchronized (stateLock) {
            ensureOpen();
            ensureGeneration(requestGeneration);
            if (loadedSegments.contains(segment.ordinal())) {
                return CompletableFuture.completedFuture(null);
            }
            CompletionStage<Void> existing = loadingSegments.get(segment.ordinal());
            if (existing != null) {
                return existing;
            }
            CompletableFuture<Void> result = new CompletableFuture<>();
            loadingSegments.put(segment.ordinal(), result);
            startSegmentLoad(segment, requestGeneration, result);
            return result;
        }
    }

    private boolean areLoaded(List<SegmentCache.SegmentRef> requested) {
        synchronized (stateLock) {
            ensureOpen();
            return requested.stream()
                    .map(SegmentCache.SegmentRef::ordinal)
                    .allMatch(loadedSegments::contains);
        }
    }

    private void startSegmentLoad(
            SegmentCache.SegmentRef segment,
            long requestGeneration,
            CompletableFuture<Void> result) {
        LoadTiming timing = new LoadTiming(System.nanoTime());
        CompletionStage<CacheEntryLease> leaseStage;
        try {
            leaseStage = segmentCache.ensureAvailable(replay, segment);
        } catch (RuntimeException exception) {
            finishSegmentLoad(segment, result, exception);
            return;
        }
        CompletionStage<ReplaySegmentReader.DecodedSegment> decodedStage = leaseStage.thenCompose(lease -> {
            timing.cached(lease.fetched());
            CompletionStage<ReplaySegmentReader.DecodedSegment> decoded;
            try {
                decoded = CompletableFuture.supplyAsync(
                        () -> timing.decode(() -> readSegment(lease, segment)),
                        ioExecutor);
            } catch (RuntimeException exception) {
                lease.close();
                return CompletableFuture.failedFuture(exception);
            }
            return decoded.whenComplete((ignored, failure) -> lease.close());
        });
        decodedStage.thenApplyAsync(
                        decoded -> {
                            long insertStart = System.nanoTime();
                            ReplaySegmentReader.DecodedSegment published =
                                    publishDecoded(segment, requestGeneration, decoded);
                            observer.segmentLoaded(timing.finish(
                                    track.id().value(), segment, decoded.frames().size(), System.nanoTime() - insertStart));
                            return published;
                        },
                        ioExecutor)
                .whenComplete((ignored, failure) -> finishSegmentLoad(segment, result, failure));
    }

    private ReplaySegmentReader.DecodedSegment readSegment(
            CacheEntryLease lease,
            SegmentCache.SegmentRef segment) {
        try {
            return validateDecoded(segmentReader.read(lease.path()), segment);
        } catch (Exception exception) {
            throw new SegmentDecodeException(segment, exception);
        }
    }

    private ReplaySegmentReader.DecodedSegment validateDecoded(
            ReplaySegmentReader.DecodedSegment decoded,
            SegmentCache.SegmentRef segment) {
        if (!replay.manifest().adapterId().equals(decoded.header().adapterId())) {
            throw new IllegalArgumentException("segment adapter id does not match replay manifest");
        }
        if (decoded.header().startElapsedNanos() != segment.startNanos()
                || decoded.header().endElapsedNanos() != segment.endNanos()) {
            throw new IllegalArgumentException(
                    "segment " + segment.ordinal() + " time bounds do not match segment reference: "
                            + "expected [" + segment.startNanos() + ", " + segment.endNanos()
                            + "] but decoded [" + decoded.header().startElapsedNanos() + ", "
                            + decoded.header().endElapsedNanos() + "]");
        }
        return decoded;
    }

    private ReplaySegmentReader.DecodedSegment publishDecoded(
            SegmentCache.SegmentRef segment,
            long requestGeneration,
            ReplaySegmentReader.DecodedSegment decoded) {
        synchronized (stateLock) {
            ensureOpen();
            ensureGeneration(requestGeneration);
            boolean retained = memoryBuffer.addSegment(
                    segment.ordinal(), decoded.frames(), decoded.frameOffsets(), pinnedLocked());
            Set<Integer> residentSegments = memoryBuffer.residentSegmentOrdinals();
            synchronizeResidencyLocked(residentSegments);
            if (!retained) {
                // A prefetch farther away than everything resident: it waits
                // until memory is freed instead of pushing out what is played.
                dropped.add(segment.ordinal());
                return decoded;
            }
            dropped.remove(segment.ordinal());
            loadedSegments.add(segment.ordinal());
            loadedDiskBytes.put(segment.ordinal(), segment.artifact().sizeBytes());
            return decoded;
        }
    }

    private void finishSegmentLoad(
            SegmentCache.SegmentRef segment,
            CompletableFuture<Void> result,
            Throwable failure) {
        synchronized (stateLock) {
            loadingSegments.remove(segment.ordinal(), result);
        }
        if (failure == null) {
            result.complete(null);
        } else {
            result.completeExceptionally(unwrap(failure));
        }
    }

    private void retainSegmentWindow(Duration position, PlaybackSpeed speed) {
        long positionNanos = toNanos(position, "position");
        long retainBehindNanos = toNanos(options.retainBehind(), "retainBehind");
        long preloadAheadNanos = scaledPreload(options.preloadAhead(), speed);
        long lowerBound = Math.max(0L, positionNanos - retainBehindNanos);
        long upperBound = Math.min(
                replay.manifest().durationNanos(),
                saturatingAdd(positionNanos, preloadAheadNanos));
        Set<Integer> retainedOrdinals = new HashSet<>();
        for (int index = 0; index < segments.size(); index++) {
            if (logicalEndNanos(index) >= lowerBound
                    && logicalStartNanos(index) <= upperBound) {
                retainedOrdinals.add(segments.get(index).ordinal());
            }
        }
        synchronized (stateLock) {
            ensureOpen();
            int before = loadedSegments.size();
            Set<Integer> residentSegments = memoryBuffer.retainSegments(
                    position,
                    options.retainBehind(),
                    Duration.ofNanos(preloadAheadNanos),
                    retainedOrdinals,
                    pinnedLocked());
            synchronizeResidencyLocked(residentSegments);
            if (loadedSegments.size() < before) {
                dropped.clear();
            }
        }
    }

    private void synchronizeResidencyLocked(Set<Integer> residentSegments) {
        for (int ordinal : loadedSegments) {
            if (!residentSegments.contains(ordinal)) {
                observer.segmentEvicted(track.id().value(), ordinal);
            }
        }
        loadedSegments.retainAll(residentSegments);
        loadedDiskBytes.keySet().retainAll(residentSegments);
    }

    /**
     * Calculates contiguous decoded coverage from logical segment intervals.
     * Segment headers retain their physical first and last frame timestamps,
     * while known quiet time before the first frame, between adjacent segments
     * and after the final frame is covered by the neighboring loaded segment.
     */
    private LoadedCoverage loadedCoverage(long positionNanos) {
        if (segments.isEmpty()) {
            // A track without segments holds only checkpoints; nothing is missing.
            return new LoadedCoverage(0L, replay.manifest().durationNanos());
        }
        synchronized (stateLock) {
            int anchor = loadedSegmentCovering(positionNanos);
            if (anchor < 0) {
                return new LoadedCoverage(positionNanos, positionNanos);
            }

            long startNanos = logicalStartNanos(anchor);
            long endNanos = logicalEndNanos(anchor);
            for (int index = anchor - 1; index >= 0; index--) {
                SegmentCache.SegmentRef segment = segments.get(index);
                if (!loadedSegments.contains(segment.ordinal())
                        || logicalEndNanos(index) < startNanos) {
                    break;
                }
                startNanos = logicalStartNanos(index);
            }
            for (int index = anchor + 1; index < segments.size(); index++) {
                SegmentCache.SegmentRef segment = segments.get(index);
                if (!loadedSegments.contains(segment.ordinal())
                        || logicalStartNanos(index) > endNanos) {
                    break;
                }
                endNanos = logicalEndNanos(index);
            }
            return new LoadedCoverage(startNanos, endNanos);
        }
    }

    private int loadedSegmentCovering(long positionNanos) {
        for (int index = 0; index < segments.size(); index++) {
            SegmentCache.SegmentRef segment = segments.get(index);
            if (loadedSegments.contains(segment.ordinal())
                    && logicalStartNanos(index) <= positionNanos
                    && logicalEndNanos(index) >= positionNanos) {
                return index;
            }
        }
        return -1;
    }

    private long logicalStartNanos(int index) {
        return index == 0 ? 0L : segments.get(index).startNanos();
    }

    private long logicalEndNanos(int index) {
        SegmentCache.SegmentRef segment = segments.get(index);
        if (index == segments.size() - 1) {
            return replay.manifest().durationNanos();
        }
        return Math.max(segment.endNanos(), segments.get(index + 1).startNanos());
    }

    private long validatePosition(Duration position) {
        long positionNanos = toNanos(position, "position");
        if (positionNanos < 0L || positionNanos > replay.manifest().durationNanos()) {
            throw new IllegalArgumentException("position is outside replay duration");
        }
        return positionNanos;
    }

    private void ensureOpen() {
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("playback buffer is closed");
            }
        }
    }

    private void ensureGeneration(long requestGeneration) {
        if (requestGeneration != generation.get()) {
            throw new IllegalStateException("playback buffer request was cleared");
        }
    }

    private static List<SegmentCache.SegmentRef> validateSegments(
            List<SegmentCache.SegmentRef> values) {
        Objects.requireNonNull(values, "segments");
        List<SegmentCache.SegmentRef> copy = values.stream()
                .map(value -> Objects.requireNonNull(value, "segments contains null"))
                .sorted(java.util.Comparator.comparingInt(SegmentCache.SegmentRef::ordinal))
                .toList();
        Set<Integer> ordinals = new HashSet<>();
        for (SegmentCache.SegmentRef segment : copy) {
            if (!ordinals.add(segment.ordinal())) {
                throw new IllegalArgumentException("duplicate segment ordinal: " + segment.ordinal());
            }
        }
        return copy;
    }

    private static long scaledPreload(Duration preload, PlaybackSpeed speed) {
        long nanos = toNanos(preload, "preloadAhead");
        return switch (speed) {
            case QUARTER -> divideCeiling(nanos, 4L);
            case HALF -> divideCeiling(nanos, 2L);
            case NORMAL -> nanos;
            case DOUBLE -> saturatingMultiply(nanos, 2L);
            case QUADRUPLE -> saturatingMultiply(nanos, 4L);
        };
    }

    private static long divideCeiling(long value, long divisor) {
        long quotient = value / divisor;
        return value % divisor == 0L ? quotient : quotient + 1L;
    }

    private static long saturatingAdd(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }

    private static long saturatingMultiply(long left, long right) {
        try {
            return Math.multiplyExact(left, right);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }

    private static long toNanos(Duration value, String name) {
        Objects.requireNonNull(value, name);
        try {
            return value.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(name + " exceeds nanosecond range", exception);
        }
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof java.util.concurrent.CompletionException completion
                && completion.getCause() != null) {
            return completion.getCause();
        }
        return failure;
    }

    /** Immutable progress snapshot for one requested timeline position. */
    public record BufferProgress(
            Duration bufferedBehind,
            Duration bufferedAhead,
            long memoryBytes,
            long diskBytes,
            boolean minimumResumeSatisfied) {

        /** Validates progress values and freezes duration semantics. */
        public BufferProgress {
            Objects.requireNonNull(bufferedBehind, "bufferedBehind");
            Objects.requireNonNull(bufferedAhead, "bufferedAhead");
            if (bufferedBehind.isNegative() || bufferedAhead.isNegative()) {
                throw new IllegalArgumentException("buffer durations must not be negative");
            }
            if (memoryBytes < 0L || diskBytes < 0L) {
                throw new IllegalArgumentException("buffer byte counters must not be negative");
            }
        }
    }

    private record LoadedCoverage(long startNanos, long endNanos) {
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

        /** A buffer on its own, with the whole budget of the options and no measurements. */
        public static Shared standalone(PlaybackBufferOptions options) {
            return new Shared(PlaybackObserver.NONE, new MemoryBudget(options.memoryBudgetBytes()));
        }
    }

    /**
     * Segments that must stay in memory: those a query waits for, and those
     * from the position to the minimum resume buffer ahead of it.
     */
    private Set<Integer> pinnedLocked() {
        Set<Integer> pinned = new HashSet<>(pinnedByQueries.keySet());
        long resumeEnd = saturatingAdd(positionNanos, toNanos(options.minimumResumeBuffer(), "minimumResumeBuffer"));
        for (int index = 0; index < segments.size(); index++) {
            if (logicalEndNanos(index) >= positionNanos && logicalStartNanos(index) <= resumeEnd) {
                pinned.add(segments.get(index).ordinal());
            }
        }
        return pinned;
    }

    private void pin(List<SegmentCache.SegmentRef> required) {
        synchronized (stateLock) {
            for (SegmentCache.SegmentRef segment : required) {
                pinnedByQueries.merge(segment.ordinal(), 1, Integer::sum);
            }
        }
    }

    private void unpin(List<SegmentCache.SegmentRef> required) {
        synchronized (stateLock) {
            for (SegmentCache.SegmentRef segment : required) {
                pinnedByQueries.computeIfPresent(segment.ordinal(), (ordinal, count) -> count > 1 ? count - 1 : null);
            }
        }
    }

    /** The stages of one segment load, for the session's measurements. */
    private static final class LoadTiming {
        private final long started;
        private volatile long cacheNanos;
        private volatile long decodeNanos;
        private volatile boolean fetched;

        private LoadTiming(long started) {
            this.started = started;
        }

        void cached(boolean wasFetched) {
            cacheNanos = System.nanoTime() - started;
            fetched = wasFetched;
        }

        <T> T decode(java.util.function.Supplier<T> work) {
            long start = System.nanoTime();
            try {
                return work.get();
            } finally {
                decodeNanos = System.nanoTime() - start;
            }
        }

        PlaybackObserver.SegmentLoad finish(int trackId, SegmentCache.SegmentRef segment, int frames, long insertNanos) {
            return new PlaybackObserver.SegmentLoad(
                    trackId, segment.ordinal(), fetched, cacheNanos, decodeNanos, insertNanos,
                    frames, segment.artifact().sizeBytes());
        }
    }

    /** Wraps a segment reader failure with the segment identity that failed. */
    private static final class SegmentDecodeException extends RuntimeException {
        private SegmentDecodeException(SegmentCache.SegmentRef segment, Throwable cause) {
            super("could not decode replay segment " + segment.ordinal(), cause);
        }
    }
}
