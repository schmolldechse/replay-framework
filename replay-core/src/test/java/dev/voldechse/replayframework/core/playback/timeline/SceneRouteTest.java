package dev.voldechse.replayframework.core.playback.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import dev.voldechse.replayframework.adapter.playback.viewer.FrameCursor;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class SceneRouteTest {

    private static final long SECOND = 1_000_000_000L;
    private static final Duration DURATION = Duration.ofSeconds(20L);

    private final TestViewer viewer = new TestViewer();

    @Test
    void aRebuildClearsTheViewBeforeTheCheckpointAndTheFramesAfterIt() throws Exception {
        RawPacketFrame checkpoint = frame(0L, 1, 1);
        RawPacketFrame after = frame(6L * SECOND, 2, 2);
        TestData data = new TestData(DURATION, List.of(checkpoint), List.of(after));

        go(6L * SECOND, BarrierTimeline.ofTimes(List.of(0L, 5L * SECOND)), true, data);

        assertEquals(List.of("reset", checkpoint, after), viewer.shown);
        assertEquals(new BarrierTimeline.Barrier(1, 5L * SECOND), data.restoredAt);
        assertEquals(List.of(PlaybackEmissionMode.RECONSTRUCTION), viewer.modes, "one handover, however large");
        assertEquals(new ShownPosition(6L * SECOND, FrameCursor.at(after)), viewer.shownPosition());
    }

    @Test
    void anIntactSceneIsMovedOnByTheFramesAfterTheLastOneShown() throws Exception {
        RawPacketFrame before = frame(2L * SECOND, 2L, 1);
        RawPacketFrame after = frame(4L * SECOND, 3L, 2);
        TestData data = new TestData(DURATION, List.of(frame(0L, 0L, 0)), List.of(before, after));
        viewer.shownAt(new ShownPosition(2L * SECOND, FrameCursor.at(before)));

        go(6L * SECOND, BarrierTimeline.ofTimes(List.of(0L, 10L * SECOND)), true, data);

        assertEquals(List.of(after), viewer.shown);
        assertEquals(new ShownPosition(6L * SECOND, FrameCursor.at(after)), viewer.shownPosition());
        assertEquals(List.of(PlaybackEmissionMode.RECONSTRUCTION), viewer.modes);
    }

    @Test
    void movingOnWithoutNewFramesKeepsTheCursor() throws Exception {
        RawPacketFrame before = frame(2L * SECOND, 2L, 1);
        viewer.shownAt(new ShownPosition(2L * SECOND, FrameCursor.at(before)));

        go(3L * SECOND, BarrierTimeline.ofTimes(List.of(0L)), true,
                new TestData(DURATION, List.of(), List.of(before)));

        assertEquals(List.of(), viewer.shown);
        assertEquals(new ShownPosition(3L * SECOND, FrameCursor.at(before)), viewer.shownPosition());
    }

    @Test
    void aBarrierInBetweenOrADamagedSceneOrAnEarlierPositionNeedsARebuild() {
        BarrierTimeline barriers = BarrierTimeline.ofTimes(List.of(0L, 5L * SECOND));
        ShownPosition shown = new ShownPosition(2L * SECOND, new FrameCursor(2L * SECOND, 2L, 1));

        assertInstanceOf(SceneRoute.Advance.class, SceneRoute.to(3L * SECOND, barriers, shown, true));
        assertInstanceOf(SceneRoute.Rebuild.class, SceneRoute.to(6L * SECOND, barriers, shown, true));
        assertInstanceOf(SceneRoute.Rebuild.class, SceneRoute.to(3L * SECOND, barriers, shown, false));
        assertInstanceOf(SceneRoute.Rebuild.class, SceneRoute.to(1L * SECOND, barriers, shown, true));
        assertInstanceOf(SceneRoute.Rebuild.class,
                SceneRoute.to(3L * SECOND, barriers, ShownPosition.START, true));
    }

    @Test
    void aRebuildWithoutFramesStandsForEverythingAtItsBarrier() throws Exception {
        go(6L * SECOND, BarrierTimeline.ofTimes(List.of(0L, 5L * SECOND)), true,
                new TestData(DURATION, List.of(frame(5L * SECOND, 5L, 0)), List.of()));

        assertEquals(new ShownPosition(6L * SECOND, FrameCursor.afterAllAt(5L * SECOND)), viewer.shownPosition());
    }

    private void go(long targetNanos, BarrierTimeline barriers, boolean intact, TestData data) throws Exception {
        SceneRoute route = SceneRoute.to(targetNanos, barriers, viewer.shownPosition(), intact);
        route.show(route.read(data).call(), viewer);
    }

    private static RawPacketFrame frame(long elapsedNanos, long serverTick, int sequence) {
        return TestTimelines.frame(elapsedNanos, serverTick, sequence);
    }
}
