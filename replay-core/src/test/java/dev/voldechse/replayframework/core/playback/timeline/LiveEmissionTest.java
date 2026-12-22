package dev.voldechse.replayframework.core.playback.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.playback.viewer.FrameCursor;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class LiveEmissionTest {

    private static final long SECOND = 1_000_000_000L;
    private static final Duration DURATION = Duration.ofSeconds(20L);

    private final TestViewer viewer = new TestViewer();

    @Test
    void showsWhatIsDueInOrderAndOnce() {
        RawPacketFrame first = frame(0L, 1, 2);
        RawPacketFrame second = frame(SECOND, 1, 1);
        RawPacketFrame third = frame(2L * SECOND, 2, 1);
        RawPacketFrame later = frame(3L * SECOND, 3, 1);
        LiveEmission emission = emission(List.of(first, second, third, later));

        assertEquals(LiveEmission.Outcome.COMPLETE, emission.showUpTo(2L * SECOND));
        assertEquals(List.of(first, second, third), viewer.frames());

        emission.showUpTo(2_500_000_000L);
        assertEquals(LiveEmission.Outcome.COMPLETE, emission.showUpTo(3L * SECOND));
        assertEquals(List.of(first, second, third, later), viewer.frames());
        assertEquals(new ShownPosition(3L * SECOND, FrameCursor.at(later)), viewer.shownPosition());
    }

    @Test
    void framesAtTheTimeOfACheckpointAreNotShownAgain() {
        RawPacketFrame atCheckpoint = frame(5L * SECOND, 5L, 1);
        RawPacketFrame later = frame(6L * SECOND, 6L, 1);
        viewer.shownAt(new ShownPosition(5L * SECOND, FrameCursor.afterAllAt(5L * SECOND)));

        emission(List.of(atCheckpoint, later)).showUpTo(6L * SECOND);

        assertEquals(List.of(later), viewer.frames());
    }

    @Test
    void aBurstIsShownInPartsWithoutLosingWhatHappenedAtTheSameTime() {
        List<RawPacketFrame> burst = IntStream.range(0, 2_500).mapToObj(index -> frame(SECOND, 20L, index)).toList();
        LiveEmission emission = emission(burst);

        assertEquals(LiveEmission.Outcome.MORE, emission.showUpTo(2L * SECOND));
        assertTrue(viewer.shownPosition().positionNanos() < SECOND, "more frames of that time follow");
        assertEquals(LiveEmission.Outcome.MORE, emission.showUpTo(2L * SECOND));
        assertEquals(LiveEmission.Outcome.COMPLETE, emission.showUpTo(2L * SECOND));

        assertEquals(burst, viewer.frames());
        assertEquals(2L * SECOND, viewer.shownPosition().positionNanos());
    }

    @Test
    void showsNothingWhileFramesAreMissing() {
        TestData data = new TestData(DURATION, List.of(), List.of(frame(SECOND, 1, 1)));
        data.loaded = false;
        LiveEmission emission = new LiveEmission(data, viewer, PlaybackObserver.NONE);

        assertEquals(LiveEmission.Outcome.MISSING, emission.showUpTo(SECOND));
        assertEquals(ShownPosition.START, viewer.shownPosition());

        data.loaded = true;
        assertEquals(LiveEmission.Outcome.COMPLETE, emission.showUpTo(SECOND));
        assertEquals(1, viewer.frames().size());
    }

    @Test
    void reportsQueriesAndFramesToTheMeasurements() {
        List<String> reports = new ArrayList<>();
        TestData data = new TestData(DURATION, List.of(),
                List.of(frame(0L, 1, 1), frame(500_000_000L, 1, 2), frame(3L * SECOND, 3, 1)));
        LiveEmission emission = new LiveEmission(data, viewer, new PlaybackObserver() {
            @Override
            public void framesQueried(long nanos, int frames) {
                reports.add("query " + frames);
            }

            @Override
            public void framesEmitted(int count, long lagNanos) {
                reports.add("sent " + count + " lag " + lagNanos);
            }
        });

        emission.showUpTo(2L * SECOND);

        assertEquals(List.of("query 2", "sent 2 lag 1500000000"), reports);
    }

    private LiveEmission emission(List<RawPacketFrame> frames) {
        return new LiveEmission(new TestData(DURATION, List.of(), frames), viewer, PlaybackObserver.NONE);
    }

    private static RawPacketFrame frame(long elapsedNanos, long serverTick, int sequence) {
        return TestTimelines.frame(elapsedNanos, serverTick, sequence);
    }
}
