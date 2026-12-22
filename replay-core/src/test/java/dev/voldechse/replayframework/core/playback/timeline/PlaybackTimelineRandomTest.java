package dev.voldechse.replayframework.core.playback.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.playback.viewer.OutboundBacklog;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.core.async.TestOwner;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Drives playbacks through random commands while everything that takes time
 * ends in a random order. Whatever happens, the viewer sees exactly the scene
 * of the position it was shown and of the world it is in, every command is
 * answered, and the playback ends once.
 */
class PlaybackTimelineRandomTest {

    private static final int RUNS = 20_000;
    private static final int STEPS = 60;
    private static final long SECOND = 1_000_000_000L;
    private static final List<String> WORLDS = List.of("minecraft:overworld", "minecraft:the_nether");

    @Test
    void everyOrderOfEventsLeavesAConsistentPlayback() {
        Map<PlaybackStatus, Integer> seen = new EnumMap<>(PlaybackStatus.class);
        for (int run = 0; run < RUNS; run++) {
            Run one = new Run(run);
            try {
                one.start();
                for (int step = 0; step < STEPS; step++) {
                    one.step();
                    seen.merge(one.timeline.snapshot().status(), 1, Integer::sum);
                }
                one.end();
            } catch (AssertionError | RuntimeException failure) {
                throw new AssertionError("run " + run + ": " + one.history, failure);
            }
        }
        for (PlaybackStatus status : PlaybackStatus.values()) {
            assertTrue(status == PlaybackStatus.PREPARING || seen.getOrDefault(status, 0) > RUNS / 10,
                    "the runs hardly reach " + status + ": " + seen);
        }
    }

    /** One playback of a replay in two worlds, each with a figure of its own that moves every second. */
    private static final class Run {
        private final Random random;
        private final TestOwner owner = new TestOwner();
        private final Data data = new Data();
        private final Viewer viewer = new Viewer();
        private final List<String> history = new ArrayList<>();
        private final List<CompletableFuture<PlaybackSnapshot>> answers = new ArrayList<>();
        private final List<PlaybackStatus> statuses = new ArrayList<>(List.of(PlaybackStatus.PREPARING));
        private final PlaybackTimeline timeline;
        private long now;
        private int ends;
        private int freed;
        /** The world the viewer's client is in. */
        private int viewerWorld;

        private Run(int seed) {
            random = new Random(seed);
            timeline = new PlaybackTimeline(
                    TestTimelines.DURATION, BarrierTimeline.ofTimes(List.of(0L, 8L * SECOND)), data, viewer,
                    () -> freed++, TestTimelines.OPTIONS, owner, Runnable::run, () -> now,
                    new PlaybackTimeline.Listener() {
                        @Override
                        public void onStatusChanged(
                                PlaybackStatus previous, PlaybackStatus current, PlaybackSnapshot snapshot) {
                            assertEquals(statuses.getLast(), previous, "a change begins where the last one ended");
                            assertTrue(previous != PlaybackStatus.CLOSED && previous != PlaybackStatus.FAILED);
                            statuses.add(current);
                        }

                        @Override
                        public void onCompleted(PlaybackSnapshot snapshot, PlaybackEndReason reason, Throwable failure) {
                            ends++;
                        }
                    },
                    PlaybackObserver.NONE);
        }

        private void start() {
            owner.hold();
            viewer.slow = true;
            note("prepare");
            answers.add(timeline.prepare().toCompletableFuture());
        }

        private void step() {
            switch (random.nextInt(20)) {
                case 0, 1 -> {
                    note("play");
                    timeline.play();
                }
                case 2 -> {
                    note("pause");
                    timeline.pause();
                }
                case 3 -> {
                    PlaybackSpeed speed = PlaybackSpeed.values()[random.nextInt(PlaybackSpeed.values().length)];
                    note("speed " + speed);
                    timeline.speed(speed);
                }
                case 4, 5 -> {
                    long target = random.nextLong(-SECOND, 22L * SECOND);
                    note("seek " + target);
                    answers.add(timeline.seekTo(Duration.ofNanos(target)).toCompletableFuture());
                }
                case 6 -> {
                    long delta = random.nextLong(-5L * SECOND, 5L * SECOND);
                    note("seek by " + delta);
                    answers.add(timeline.seekBy(Duration.ofNanos(delta)).toCompletableFuture());
                }
                case 7 -> switchWorld(random.nextInt(2));
                case 8, 9, 10 -> {
                    note("the viewer takes what was sent");
                    viewer.take();
                }
                case 11, 12, 13 -> {
                    if (owner.held() > 0) {
                        int index = random.nextInt(owner.held());
                        note("ends elsewhere " + index);
                        owner.release(index);
                    }
                }
                case 14 -> {
                    data.loaded = random.nextInt(3) > 0;
                    note("loaded " + data.loaded);
                    owner.pass();
                }
                case 15 -> {
                    viewer.backlog = random.nextInt(3) > 0
                            ? OutboundBacklog.EMPTY
                            : new OutboundBacklog(5, Duration.ofMillis(random.nextInt(2_000)));
                    note("backlog " + viewer.backlog);
                    owner.pass();
                }
                case 16 -> {
                    switch (random.nextInt(24)) {
                        case 0 -> {
                            note("close");
                            answers.add(timeline.close(PlaybackEndReason.CLOSED).toCompletableFuture());
                        }
                        case 1 -> {
                            note("close now");
                            answers.add(timeline.closeNow(PlaybackEndReason.VIEWER_DISCONNECTED).toCompletableFuture());
                        }
                        case 2 -> {
                            note("connection breaks");
                            timeline.failFromBridge(new IllegalStateException("broken"));
                        }
                        default -> {
                            // The playback goes on.
                        }
                    }
                }
                default -> {
                    now += random.nextLong(3L * SECOND);
                    note("time " + now);
                    owner.pass();
                }
            }
            check();
        }

        private void switchWorld(int world) {
            note("switch to " + world);
            answers.add(timeline.switchWorld(WORLDS.get(world), () -> {
                // A move ends when the work it runs in is released, one way or the other.
                if (random.nextInt(4) == 0) {
                    return CompletableFuture.failedFuture(new IllegalStateException("not moved"));
                }
                viewerWorld = world;
                return CompletableFuture.completedFuture(null);
            }, () -> data.world = world).toCompletableFuture());
        }

        /** The viewer sees the scene of the position it was served to, once it took everything. */
        private void check() {
            assertTrue(viewer.violations.isEmpty(), () -> String.join("\n", viewer.violations));
            ShownPosition shown = viewer.shownPosition();
            if (viewer.upToDate()) {
                assertEquals(Data.stateAt(viewer.shownWorld, shown.positionNanos()), viewer.figure,
                        "the scene at " + shown);
            }
            PlaybackSnapshot snapshot = timeline.snapshot();
            assertTrue(!snapshot.position().isNegative()
                    && snapshot.position().compareTo(TestTimelines.DURATION) <= 0);
            assertEquals(statuses.getLast(), snapshot.status());
            boolean over = snapshot.status() == PlaybackStatus.CLOSED || snapshot.status() == PlaybackStatus.FAILED;
            assertEquals(over ? 1 : 0, ends);
            assertEquals(over ? 1 : 0, freed);
            assertEquals(over ? 1 : 0, viewer.closes);
            assertEquals(over ? 1 : 0, data.closes);
        }

        /** Lets everything end that is under way, and closes the playback. */
        private void end() {
            note("everything ends");
            data.loaded = true;
            viewer.backlog = OutboundBacklog.EMPTY;
            viewer.slow = false;
            owner.releaseAll();
            viewer.take();
            owner.releaseAll();
            owner.pass();
            check();
            assertTrue(timeline.snapshot().status() == PlaybackStatus.CLOSED
                    || timeline.snapshot().status() == PlaybackStatus.FAILED
                    || viewer.upToDate(), "the viewer sees the scene in the end");
            PlaybackSnapshot settled = timeline.snapshot();
            assertTrue(settled.status() != PlaybackStatus.PREPARING && settled.status() != PlaybackStatus.BUFFERING,
                    () -> "it still waits: " + settled);
            for (CompletableFuture<PlaybackSnapshot> answer : answers) {
                assertTrue(answer.isDone(), "every command is answered");
            }
            note("close");
            assertTrue(timeline.close(PlaybackEndReason.CLOSED).toCompletableFuture().isDone());
            check();
        }

        private void note(String event) {
            history.add(event);
        }

        /** A figure per world that takes a step of its own length every half second. */
        private static final class Data extends TestData {
            private int world;

            private Data() {
                super(TestTimelines.DURATION, List.of(), List.of());
            }

            /** The figure of a world at a time: {@code world * 1000 + steps}. */
            private static int stateAt(int world, long nanos) {
                return world * 1_000 + (int) (nanos / (SECOND / 2L));
            }

            private static List<RawPacketFrame> steps(int world, long startNanos, long endNanos) {
                return IntStream.rangeClosed(1, 40)
                        .mapToObj(step -> new RawPacketFrame(step * (SECOND / 2L), step * 10L, 0, world, step(1)))
                        .filter(frame -> frame.elapsedNanos() >= startNanos && frame.elapsedNanos() < endNanos)
                        .toList();
            }

            private static PacketPayload step(int value) {
                return PacketPayload.copyOf(
                        ByteBuffer.allocate(4).putInt(value).array());
            }

            @Override
            public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
                assertTrue(loaded, "only what is in memory is asked for");
                return steps(world, startNanos, endNanos);
            }

            @Override
            public Callable<Excerpt> restore(BarrierTimeline.Barrier barrier, long endNanos) {
                int restored = world;
                return () -> new Excerpt(
                        List.of(RawPacketFrame.untimed(restored, step(stateAt(restored, barrier.elapsedNanos())))),
                        steps(restored, barrier.elapsedNanos() + 1L, endNanos), () -> {
                        });
            }

            @Override
            public Callable<Excerpt> read(long startNanos, long endNanos) {
                int read = world;
                return () -> new Excerpt(List.of(), steps(read, startNanos, endNanos), () -> {
                });
            }
        }

        /**
         * The viewer's client: it adds up the steps it receives. What is sent
         * waits until the viewer takes it, and may be discarded before.
         */
        private final class Viewer extends TestViewer {
            private final List<String> violations = new ArrayList<>();
            private final List<Runnable> underWay = new ArrayList<>();
            private int figure;
            private int shownWorld = -1;
            /** Whether something was discarded that no rebuild has replaced yet. */
            private boolean damaged;

            @Override
            protected void resetView() {
                underWay.add(() -> {
                    figure = 0;
                    shownWorld = viewerWorld;
                    damaged = false;
                });
            }

            @Override
            protected void deliver(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
                if (closes > 0) {
                    violations.add("frames after the end");
                }
                for (RawPacketFrame frame : frames) {
                    if (frame.packetId() != viewerWorld) {
                        violations.add("a frame of world " + frame.packetId() + " for a viewer in " + viewerWorld);
                    }
                    underWay.add(() -> figure += ByteBuffer.wrap(frame.payload().toByteArray()).getInt());
                }
                if (!slow) {
                    arrive();
                }
            }

            @Override
            void take() {
                arrive();
                super.take();
            }

            private void arrive() {
                underWay.forEach(Runnable::run);
                underWay.clear();
            }

            @Override
            public void discardQueuedReplayPackets() {
                damaged |= !underWay.isEmpty();
                underWay.clear();
                super.discardQueuedReplayPackets();
            }

            /** Whether the client shows everything that was sent. */
            private boolean upToDate() {
                return shownWorld >= 0 && underWay.isEmpty() && !damaged;
            }

            @Override
            public void viewWorld(String recordedWorld) {
                if (WORLDS.indexOf(recordedWorld) != viewerWorld) {
                    violations.add("shows " + recordedWorld + " to a viewer in " + viewerWorld);
                }
            }
        }
    }
}
