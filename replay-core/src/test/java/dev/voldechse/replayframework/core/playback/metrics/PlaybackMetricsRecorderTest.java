package dev.voldechse.replayframework.core.playback.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackDiagnostic;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PlaybackMetricsRecorderTest {

    private static final long MS = 1_000_000L;

    private long now = 1_000 * MS;
    private final List<PlaybackDiagnostic.Kind> alerts = new ArrayList<>();
    private final PlaybackMetricsRecorder recorder = new PlaybackMetricsRecorder(
            "session", PlaybackDiagnosticsSettings.DEFAULTS, () -> now, (kind, duration) -> alerts.add(kind));

    @Test
    void countsBufferingEpisodesAndTellsStallsFromSeeks() {
        recorder.statusChanged(PlaybackStatus.PAUSED, PlaybackStatus.BUFFERING);
        now += 300 * MS;
        recorder.statusChanged(PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING);
        recorder.bufferingCause(PlaybackObserver.BufferingCause.DATA);
        recorder.statusChanged(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING);
        now += 1_500 * MS;
        recorder.statusChanged(PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING);
        recorder.bufferingCause(PlaybackObserver.BufferingCause.DATA);
        recorder.statusChanged(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING);
        now += 200 * MS;

        PlaybackMetrics.Buffering buffering = recorder.metrics().buffering();

        assertEquals(3, buffering.episodes());
        assertEquals(2, buffering.stalls());
        assertEquals(Duration.ofMillis(2_000), buffering.total(), "the running episode counts");
        assertEquals(Duration.ofMillis(1_500), buffering.longest());
        assertEquals(Optional.of(Duration.ofMillis(200)), buffering.current());
        assertEquals(List.of(PlaybackDiagnostic.Kind.STALL), alerts, "only the stall above 1 s is reported");
    }

    @Test
    void aStallForTheViewersConnectionIsItsOwnKind() {
        recorder.outbound(() -> 42);
        recorder.bufferingCause(PlaybackObserver.BufferingCause.VIEWER);
        recorder.statusChanged(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING);
        now += 1_500 * MS;
        recorder.statusChanged(PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING);
        recorder.bufferingCause(PlaybackObserver.BufferingCause.DATA);
        recorder.statusChanged(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING);
        now += 1_500 * MS;
        recorder.statusChanged(PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING);

        assertEquals(List.of(PlaybackDiagnostic.Kind.VIEWER_STALL, PlaybackDiagnostic.Kind.STALL), alerts);
        assertEquals(2, recorder.metrics().buffering().stalls());
    }

    @Test
    void aSeekWhilePlayingIsNoStallHoweverLongItTakes() {
        recorder.statusChanged(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING);
        now += 1_500 * MS;
        recorder.statusChanged(PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING);

        assertEquals(List.of(), alerts);
        assertEquals(1, recorder.metrics().buffering().episodes());
        assertEquals(0, recorder.metrics().buffering().stalls());
    }

    @Test
    void reportsSlowLoadsAndReloadsShortlyAfterEviction() {
        recorder.segmentLoaded(load(3, 10 * MS));
        recorder.segmentEvicted(1, 3);
        now += 2_000 * MS;
        recorder.segmentLoaded(load(3, 400 * MS));
        recorder.segmentEvicted(1, 4);
        now += 10_001 * MS;
        recorder.segmentLoaded(load(4, 10 * MS));

        PlaybackMetrics.Segments segments = recorder.metrics().segments();

        assertEquals(3, segments.loads());
        assertEquals(2, segments.evictions());
        assertEquals(1, segments.reloadsAfterEviction(), "segment 4 came back after more than 5 s");
        assertEquals(List.of(PlaybackDiagnostic.Kind.RELOAD_AFTER_EVICTION, PlaybackDiagnostic.Kind.SLOW_SEGMENT_LOAD),
                alerts);
        assertEquals(Duration.ofMillis(400), segments.decode().lastMinute().max());
        assertEquals(1, segments.decode().lastTenSeconds().count(), "the first two loads are older than 10 s");
    }

    @Test
    void measuresQueriesEmissionAndMemory() {
        recorder.bufferOpened(() -> new PlaybackObserver.Residency(2, 1_000, 64_000, 128_000));
        recorder.bufferOpened(() -> new PlaybackObserver.Residency(1, 500, 32_000, 128_000));
        recorder.outbound(() -> 7);
        for (int query = 1; query <= 100; query++) {
            recorder.framesQueried(query * MS / 10, 1024);
            recorder.framesEmitted(1024, 3 * MS);
        }
        now += 1_000 * MS;

        PlaybackMetrics metrics = recorder.metrics();

        assertEquals(new PlaybackMetrics.Buffer(3, 1_500, 96_000, 128_000), metrics.buffer(), "one shared budget");
        assertEquals(102_400, metrics.scheduler().framesEmitted());
        assertEquals(10_240.0, metrics.scheduler().framesPerSecond(), 0.001, "102,400 frames in 10 s");
        assertEquals(Duration.ofMillis(3), metrics.scheduler().lag());
        PlaybackMetrics.Window query = metrics.scheduler().query().lastTenSeconds();
        assertEquals(100, query.count());
        assertEquals(Duration.ofNanos(5 * MS), query.median());
        assertEquals(Duration.ofNanos(9_500_000L), query.p95());
        assertEquals(new PlaybackMetrics.Outbound(7, 7), metrics.outbound());
        assertTrue(recorder.summary().contains("0 stalls"), recorder.summary());
    }

    @Test
    void framesPerSecondStaysRightWhenMoreEmissionsArriveThanTheWindowsHold() {
        // #16 test run: 2.5 million frames in 100 s were shown as 7,000/s,
        // because a window of samples held only the latest 65,536 emissions.
        for (int emission = 0; emission < 200_000; emission++) {
            recorder.framesEmitted(5, 0L);
        }
        now += 1_000 * MS;

        assertEquals(100_000.0, recorder.metrics().scheduler().framesPerSecond(), 0.001);
    }

    private static PlaybackObserver.SegmentLoad load(int ordinal, long decodeNanos) {
        return new PlaybackObserver.SegmentLoad(1, ordinal, false, MS, decodeNanos, MS, 1_000, 50_000);
    }
}
