package dev.voldechse.replayframework.core.playback.metrics;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackDiagnostic;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * The measurements of one playback session, and its stall monitor.
 *
 * <p>The playback path reports to it as a {@link PlaybackObserver};
 * {@link #metrics()} turns the counters into the API record. When a report
 * crosses a threshold of the {@link PlaybackDiagnosticsSettings}, the
 * recorder raises it once through its {@link Alerts}. Every report is also
 * a JDK Flight Recorder event.</p>
 */
public final class PlaybackMetricsRecorder implements PlaybackObserver {

    /** Receives what crossed a threshold. */
    @FunctionalInterface
    public interface Alerts {
        /** Ignores every alert. */
        Alerts NONE = (kind, duration) -> {
        };

        /**
         * Something crossed a threshold.
         *
         * @param kind what
         * @param duration how long it took
         */
        void raise(PlaybackDiagnostic.Kind kind, Duration duration);
    }

    private final String session;
    private final PlaybackDiagnosticsSettings settings;
    private final LongSupplier clock;
    private final Alerts alerts;
    private final long openedAt;
    private final GcTotals gcAtOpen = GcTotals.now();
    private final List<ResidencySource> buffers = new CopyOnWriteArrayList<>();
    /** Nothing is queued for the viewer before its bridge opened. */
    private volatile IntSupplier outboundDepth = () -> 0;
    /** The cause the playback reported for the status change that follows. */
    private volatile BufferingCause pendingCause = BufferingCause.DATA;

    private final Object bufferingLock = new Object();
    private long episodes;
    private long stalls;
    private long bufferingNanos;
    private long longestEpisodeNanos;
    private long episodeStart = -1L;
    private boolean episodeIsStall;
    private BufferingCause episodeCause = BufferingCause.DATA;

    private final LongAdder loads = new LongAdder();
    private final LongAdder fetched = new LongAdder();
    private final LongAdder evictions = new LongAdder();
    private final LongAdder reloads = new LongAdder();
    private final Map<Long, Long> evictedAt = new ConcurrentHashMap<>();
    private final RollingWindow loadTimes = new RollingWindow();
    private final RollingWindow decodeTimes = new RollingWindow();
    private final RollingWindow insertTimes = new RollingWindow();
    private final RollingWindow queryTimes = new RollingWindow();
    private final SecondCounter emissions = new SecondCounter();
    private final AtomicLong framesEmitted = new AtomicLong();
    private final AtomicLong lagNanos = new AtomicLong();
    private final AtomicInteger outboundPeak = new AtomicInteger();

    /**
     * Creates the measurements of one session.
     *
     * @param session session ID, for events and log lines
     * @param settings thresholds of the stall monitor
     * @param clock the {@link System#nanoTime()} clock
     * @param alerts receives what crossed a threshold
     */
    public PlaybackMetricsRecorder(
            String session, PlaybackDiagnosticsSettings settings, LongSupplier clock, Alerts alerts) {
        this.session = Objects.requireNonNull(session, "session");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.alerts = Objects.requireNonNull(alerts, "alerts");
        this.openedAt = clock.getAsLong();
    }

    /**
     * Sets where the depth of the viewer's outbound queue is read, once the
     * viewer's bridge opened.
     *
     * @param depth reads the operations waiting for the viewer's connection
     */
    public void outbound(IntSupplier depth) {
        this.outboundDepth = Objects.requireNonNull(depth, "depth");
    }

    @Override
    public void bufferingCause(BufferingCause cause) {
        pendingCause = Objects.requireNonNull(cause, "cause");
    }

    @Override
    public void statusChanged(PlaybackStatus previous, PlaybackStatus current) {
        long now = clock.getAsLong();
        // The cause belongs to this change only; any other change starts from data.
        BufferingCause cause = pendingCause;
        pendingCause = BufferingCause.DATA;
        long ended = -1L;
        boolean endedStall = false;
        BufferingCause endedCause;
        synchronized (bufferingLock) {
            if (current == PlaybackStatus.BUFFERING && episodeStart < 0L) {
                episodeStart = now;
                episodeIsStall = previous == PlaybackStatus.PLAYING;
                episodeCause = cause;
                episodes++;
                if (episodeIsStall) {
                    stalls++;
                }
            } else if (current != PlaybackStatus.BUFFERING && episodeStart >= 0L) {
                ended = now - episodeStart;
                endedStall = episodeIsStall;
                bufferingNanos += ended;
                longestEpisodeNanos = Math.max(longestEpisodeNanos, ended);
                episodeStart = -1L;
            }
            endedCause = episodeCause;
        }
        if (ended < 0L) {
            return;
        }
        PlaybackEvents.Buffering event = new PlaybackEvents.Buffering();
        if (event.isEnabled()) {
            event.session = session;
            event.stall = endedStall;
            event.cause = endedCause.name();
            event.lengthNanos = ended;
            event.commit();
        }
        if (endedStall && ended > settings.stallThreshold().toNanos()) {
            alerts.raise(endedCause == BufferingCause.VIEWER
                    ? PlaybackDiagnostic.Kind.VIEWER_STALL
                    : PlaybackDiagnostic.Kind.STALL, Duration.ofNanos(ended));
        }
    }

    @Override
    public void segmentLoaded(SegmentLoad load) {
        long now = clock.getAsLong();
        loads.increment();
        if (load.fetched()) {
            fetched.increment();
        }
        loadTimes.add(now, load.totalNanos());
        decodeTimes.add(now, load.decodeNanos());
        insertTimes.add(now, load.insertNanos());

        Long evicted = evictedAt.remove(key(load.track(), load.ordinal()));
        boolean reload = evicted != null && now - evicted < settings.reloadWindow().toNanos();
        if (reload) {
            reloads.increment();
        }
        PlaybackEvents.SegmentLoad event = new PlaybackEvents.SegmentLoad();
        if (event.isEnabled()) {
            event.session = session;
            event.track = load.track();
            event.ordinal = load.ordinal();
            event.fetched = load.fetched();
            event.cacheNanos = load.cacheNanos();
            event.decodeNanos = load.decodeNanos();
            event.insertNanos = load.insertNanos();
            event.frames = load.frames();
            event.storedBytes = load.storedBytes();
            event.reload = reload;
            event.commit();
        }
        if (reload) {
            alerts.raise(PlaybackDiagnostic.Kind.RELOAD_AFTER_EVICTION, Duration.ofNanos(now - evicted));
        }
        if (load.totalNanos() > settings.slowLoadThreshold().toNanos()) {
            alerts.raise(PlaybackDiagnostic.Kind.SLOW_SEGMENT_LOAD, Duration.ofNanos(load.totalNanos()));
        }
    }

    @Override
    public void segmentEvicted(int track, int ordinal) {
        evictions.increment();
        evictedAt.put(key(track, ordinal), clock.getAsLong());
        PlaybackEvents.Eviction event = new PlaybackEvents.Eviction();
        if (event.isEnabled()) {
            event.session = session;
            event.track = track;
            event.ordinal = ordinal;
            event.commit();
        }
    }

    @Override
    public void framesQueried(long nanos, int frames) {
        queryTimes.add(clock.getAsLong(), nanos);
        if (nanos >= PlaybackEvents.FrameQuery.THRESHOLD_NANOS) {
            PlaybackEvents.FrameQuery event = new PlaybackEvents.FrameQuery();
            if (event.isEnabled()) {
                event.session = session;
                event.frames = frames;
                event.queryNanos = nanos;
                event.commit();
            }
        }
    }

    @Override
    public void framesEmitted(int count, long lag) {
        if (count <= 0) {
            return;
        }
        emissions.add(clock.getAsLong(), count);
        framesEmitted.addAndGet(count);
        lagNanos.set(Math.max(0L, lag));
        outboundPeak.accumulateAndGet(readOutbound(), Math::max);
    }

    @Override
    public void bufferOpened(ResidencySource source) {
        buffers.add(Objects.requireNonNull(source, "source"));
    }

    /**
     * The measurements now.
     *
     * @return the API record
     */
    public PlaybackMetrics metrics() {
        long now = clock.getAsLong();
        PlaybackMetrics.Buffering buffering;
        synchronized (bufferingLock) {
            long running = episodeStart < 0L ? -1L : now - episodeStart;
            buffering = new PlaybackMetrics.Buffering(
                    episodes,
                    stalls,
                    Duration.ofNanos(bufferingNanos + Math.max(0L, running)),
                    Duration.ofNanos(Math.max(longestEpisodeNanos, running)),
                    running < 0L ? Optional.empty() : Optional.of(Duration.ofNanos(running)));
        }
        Residency residency = residency();
        int depth = readOutbound();
        GcTotals gc = GcTotals.now();
        return new PlaybackMetrics(
                Duration.ofNanos(now - openedAt),
                buffering,
                new PlaybackMetrics.Segments(
                        loads.sum(), fetched.sum(), evictions.sum(), reloads.sum(),
                        loadTimes.timing(now), decodeTimes.timing(now), insertTimes.timing(now)),
                new PlaybackMetrics.Buffer(
                        residency.segments(), residency.frames(), residency.accountedBytes(), residency.budgetBytes()),
                new PlaybackMetrics.Scheduler(
                        framesEmitted.get(),
                        emissions.perSecond(now, 10),
                        queryTimes.timing(now),
                        Duration.ofNanos(lagNanos.get())),
                new PlaybackMetrics.Outbound(depth, Math.max(depth, outboundPeak.get())),
                new PlaybackMetrics.Gc(
                        Math.max(0L, gc.collections - gcAtOpen.collections),
                        Duration.ofMillis(Math.max(0L, gc.millis - gcAtOpen.millis))));
    }

    /**
     * One line for the log when the session closes.
     *
     * @return the summary
     */
    public String summary() {
        PlaybackMetrics metrics = metrics();
        return "playback " + session + " closed after " + millis(metrics.open().toNanos())
                + ": " + metrics.buffering().stalls() + " stalls (" + millis(metrics.buffering().total().toNanos())
                + " buffering, longest " + millis(metrics.buffering().longest().toNanos()) + "), "
                + metrics.segments().loads() + " segment loads, " + metrics.segments().evictions() + " evictions, "
                + metrics.segments().reloadsAfterEviction() + " reloads after eviction, "
                + metrics.scheduler().framesEmitted() + " frames sent, query p95 "
                + millis(metrics.scheduler().query().lastMinute().p95().toNanos()) + " in the last minute";
    }

    private Residency residency() {
        int segments = 0;
        long frames = 0L;
        long accounted = 0L;
        long budget = 0L;
        for (ResidencySource source : buffers) {
            Residency residency = source.residency();
            segments += residency.segments();
            frames += residency.frames();
            accounted += residency.accountedBytes();
            // The buffers of a session share one budget.
            budget = Math.max(budget, residency.budgetBytes());
        }
        return new Residency(segments, frames, accounted, budget);
    }

    private int readOutbound() {
        try {
            return Math.max(0, outboundDepth.getAsInt());
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private static long key(int track, int ordinal) {
        return ((long) track << 32) | (ordinal & 0xFFFFFFFFL);
    }

    private static String millis(long nanos) {
        return Math.round(nanos / 1_000_000.0) + " ms";
    }

    /** Collections and collection time of every collector. */
    private record GcTotals(long collections, long millis) {
        static GcTotals now() {
            long collections = 0L;
            long millis = 0L;
            for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
                collections += Math.max(0L, bean.getCollectionCount());
                millis += Math.max(0L, bean.getCollectionTime());
            }
            return new GcTotals(collections, millis);
        }
    }
}
