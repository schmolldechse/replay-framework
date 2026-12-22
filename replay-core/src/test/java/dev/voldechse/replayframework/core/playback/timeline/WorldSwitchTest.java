package dev.voldechse.replayframework.core.playback.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.core.async.TestOwner;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

/**
 * A world switch is one operation of the timeline: nothing of the old world
 * reaches the viewer after it moved, and nothing of the new world before.
 */
final class WorldSwitchTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    /** The packet ID of a test frame says which world it is of. */
    private static final List<String> WORLDS = List.of(OVERWORLD, NETHER);

    @Test
    void aSwitchSendsTheNewSceneOnlyAfterTheViewerMoved() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        fixture.events.clear();

        fixture.timeline.switchWorld(NETHER, fixture::move, () -> fixture.select(NETHER)).toCompletableFuture().join();

        assertEquals(List.of("move:" + NETHER, "select:" + NETHER, "reset", "send:" + NETHER), fixture.events);
        assertEquals(NETHER, fixture.bridge.viewedWorld().orElseThrow());
        assertTrue(fixture.violations.isEmpty(), fixture.violations.toString());
        fixture.timeline.close(PlaybackEndReason.CLOSED).toCompletableFuture().join();
    }

    @Test
    void twentyRapidSwitchesNeverSendAFrameOfTheWorldTheViewerLeft() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        for (int index = 0; index < 20; index++) {
            String world = index % 2 == 0 ? NETHER : OVERWORLD;
            fixture.timeline.switchWorld(world, fixture::move, () -> fixture.select(world))
                    .toCompletableFuture().join();
        }

        assertTrue(fixture.violations.isEmpty(), fixture.violations.toString());
        assertEquals(OVERWORLD, fixture.bridge.viewedWorld().orElseThrow());
        assertEquals(PlaybackStatus.PAUSED, fixture.timeline.snapshot().status());
        fixture.timeline.close(PlaybackEndReason.CLOSED).toCompletableFuture().join();
    }

    @Test
    void aViewerThatDidNotMoveKeepsItsWorldAndTheOldSceneIsBuiltAgain() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        fixture.events.clear();
        IllegalStateException rejected = new IllegalStateException("teleport rejected");

        CompletionStage<PlaybackSnapshot> switching = fixture.timeline.switchWorld(
                NETHER,
                () -> CompletableFuture.failedFuture(rejected),
                () -> fixture.select(NETHER));

        CompletionException failure = assertThrows(
                CompletionException.class, () -> switching.toCompletableFuture().join());
        assertSame(rejected, failure.getCause());
        assertEquals(List.of("reset", "send:" + OVERWORLD), fixture.events);
        assertEquals(OVERWORLD, fixture.bridge.viewedWorld().orElseThrow());
        assertEquals(PlaybackStatus.PAUSED, fixture.timeline.snapshot().status());
        fixture.timeline.close(PlaybackEndReason.CLOSED).toCompletableFuture().join();
    }

    @Test
    void aViewerInTheWrongWorldFailsThePlayback() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        ViewerPlacementException mismatch =
                new ViewerPlacementException("overworld cannot show the nether");

        CompletionStage<PlaybackSnapshot> switching = fixture.timeline.switchWorld(
                NETHER,
                fixture::move,
                () -> {
                    throw mismatch;
                });

        CompletionException failure = assertThrows(
                CompletionException.class, () -> switching.toCompletableFuture().join());
        assertInstanceOf(ViewerPlacementException.class, failure.getCause());
        assertEquals(PlaybackStatus.FAILED, fixture.timeline.snapshot().status());
    }

    @Test
    void aSeekDuringTheMoveWaitsAndBuildsTheNewWorld() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        fixture.events.clear();
        CompletableFuture<Void> arrival = new CompletableFuture<>();
        fixture.owner.hold();

        CompletionStage<PlaybackSnapshot> switching = fixture.timeline.switchWorld(
                NETHER,
                () -> {
                    fixture.events.add("move:" + NETHER);
                    fixture.viewerWorld = NETHER;
                    return arrival;
                },
                () -> fixture.select(NETHER));
        CompletionStage<PlaybackSnapshot> seeking = fixture.timeline.seekTo(Duration.ofSeconds(5L));
        assertFalse(seeking.toCompletableFuture().isDone());

        arrival.complete(null);
        fixture.owner.releaseAll();
        seeking.toCompletableFuture().join();
        switching.toCompletableFuture().join();

        assertEquals(List.of("move:" + NETHER, "select:" + NETHER, "reset", "send:" + NETHER), fixture.events);
        assertTrue(fixture.violations.isEmpty(), fixture.violations.toString());
        assertEquals(NETHER, fixture.bridge.viewedWorld().orElseThrow());
        fixture.timeline.close(PlaybackEndReason.CLOSED).toCompletableFuture().join();
    }

    @Test
    void aSwitchDuringTheMoveWaitsAndMovesTheViewerAgain() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        fixture.events.clear();
        CompletableFuture<Void> arrival = new CompletableFuture<>();
        fixture.owner.hold();

        CompletionStage<PlaybackSnapshot> first = fixture.timeline.switchWorld(NETHER, () -> {
            fixture.move(NETHER);
            return arrival;
        }, () -> fixture.select(NETHER));
        CompletionStage<PlaybackSnapshot> second = fixture.timeline.switchWorld(
                OVERWORLD, () -> fixture.move(OVERWORLD), () -> fixture.select(OVERWORLD));
        assertEquals(1, fixture.owner.held(), "one move at a time");
        assertFalse(first.toCompletableFuture().isDone(), "nobody knows yet whether the viewer moved");
        arrival.complete(null);
        fixture.owner.releaseAll();

        first.toCompletableFuture().join();
        second.toCompletableFuture().join();
        assertEquals(List.of(
                "move:" + NETHER, "select:" + NETHER, "move:" + OVERWORLD, "select:" + OVERWORLD,
                "reset", "send:" + OVERWORLD), fixture.events);
        assertTrue(fixture.violations.isEmpty(), fixture.violations.toString());
    }

    @Test
    void whoeverAskedForASwitchHearsThatTheViewerDidNotMoveAlsoWhenASeekFollowed() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        IllegalStateException rejected = new IllegalStateException("teleport rejected");
        fixture.owner.hold();

        CompletionStage<PlaybackSnapshot> switching = fixture.timeline.switchWorld(
                NETHER, () -> CompletableFuture.failedFuture(rejected), () -> fixture.select(NETHER));
        CompletionStage<PlaybackSnapshot> seeking = fixture.timeline.seekTo(Duration.ofSeconds(5L));
        fixture.owner.releaseAll();

        assertSame(rejected, assertThrows(
                CompletionException.class, () -> switching.toCompletableFuture().join()).getCause());
        assertEquals(Duration.ofSeconds(5L), seeking.toCompletableFuture().join().position());
        assertEquals(OVERWORLD, fixture.bridge.viewedWorld().orElseThrow());
    }

    @Test
    void aSwitchThatWasReplacedBeforeTheViewerLeftDoesNotMoveIt() {
        Fixture fixture = new Fixture();
        fixture.prepare();
        fixture.events.clear();
        fixture.bridge.slow = true;

        CompletionStage<PlaybackSnapshot> switching = fixture.timeline.switchWorld(
                NETHER, () -> fixture.move(NETHER), () -> fixture.select(NETHER));
        CompletionStage<PlaybackSnapshot> seeking = fixture.timeline.seekTo(Duration.ofSeconds(5L));
        fixture.bridge.take();
        fixture.bridge.take();

        seeking.toCompletableFuture().join();
        assertTrue(switching.toCompletableFuture().isDone());
        assertEquals(List.of("reset", "send:" + OVERWORLD), fixture.events);
    }

    /** One timeline over a fake viewer that notes what it is sent in which order. */
    private static final class Fixture {
        final List<String> events = new ArrayList<>();
        final List<String> violations = new ArrayList<>();
        final Bridge bridge = new Bridge();
        final TestOwner owner = new TestOwner();
        final PlaybackTimeline timeline = TestTimelines.timeline(
                new Data(), bridge, owner, System::nanoTime, TestTimelines.SILENT);
        /** The world the viewer's client is in. */
        String viewerWorld = OVERWORLD;
        /** The world whose scene the data returns. */
        String sceneWorld = OVERWORLD;

        void prepare() {
            bridge.viewWorld(OVERWORLD);
            timeline.prepare().toCompletableFuture().join();
        }

        CompletionStage<Void> move() {
            String target = sceneWorld.equals(NETHER) ? OVERWORLD : NETHER;
            return move(target);
        }

        CompletionStage<Void> move(String target) {
            events.add("move:" + target);
            viewerWorld = target;
            return CompletableFuture.completedFuture(null);
        }

        void select(String world) {
            events.add("select:" + world);
            sceneWorld = world;
        }

        private final class Bridge extends TestViewer {
            private String viewed;

            @Override
            public void viewWorld(String recordedWorld) {
                viewed = recordedWorld;
            }

            Optional<String> viewedWorld() {
                return Optional.ofNullable(viewed);
            }

            @Override
            protected void resetView() {
                events.add("reset");
            }

            @Override
            protected void deliver(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
                for (RawPacketFrame frame : frames) {
                    String world = WORLDS.get(frame.packetId());
                    events.add("send:" + world);
                    if (!world.equals(viewerWorld)) {
                        violations.add("frame of " + world + " sent to a viewer in " + viewerWorld);
                    }
                }
            }
        }

        private final class Data extends TestData {
            Data() {
                super(TestTimelines.DURATION, List.of(), List.of());
            }

            @Override
            public Callable<Excerpt> restore(BarrierTimeline.Barrier barrier, long endNanos) {
                RawPacketFrame scene = RawPacketFrame.untimed(
                        WORLDS.indexOf(sceneWorld), PacketPayload.copyOf(new byte[0]));
                return () -> new Excerpt(List.of(scene), List.of(), () -> {
                });
            }
        }
    }
}
