package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.FrameCursor;
import dev.voldechse.replayframework.adapter.playback.ShownPosition;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Proves that linear playback and seek sequences produce the same client state
 * at the same replay time.
 *
 * <p>The probe folds the delivered frames into a small semantic model: entity
 * presence, position and name. It is intentionally independent of a Minecraft
 * version; the shared scheduler and seek cursor are what this test exercises.
 * The model is the seed of the state-hash harness that case 022 extends with
 * the full scene state.</p>
 */
final class PlaybackPathIndependenceTest {

    private static final Duration DURATION = Duration.ofSeconds(20L);
    private static final long SECOND = 1_000_000_000L;
    private static final List<RawPacketFrame> CHECKPOINT = List.of(
            ClientStateProbe.spawn(0L, 0L, 0, 1, 0L, "one"),
            ClientStateProbe.spawn(0L, 0L, 1, 2, 100L, "two"));
    private static final List<RawPacketFrame> DELTAS = List.of(
            ClientStateProbe.move(1 * SECOND, 1L, 0, 1, 10L),
            ClientStateProbe.move(2 * SECOND, 2L, 0, 2, 20L),
            ClientStateProbe.remove(3 * SECOND, 3L, 0, 1),
            ClientStateProbe.spawn(4 * SECOND, 4L, 0, 3, 0L, "three"),
            ClientStateProbe.move(5 * SECOND, 5L, 0, 3, 5L),
            ClientStateProbe.rename(6 * SECOND, 6L, 0, 2, "renamed"),
            ClientStateProbe.move(10 * SECOND, 10L, 0, 2, 50L),
            ClientStateProbe.remove(15 * SECOND, 15L, 0, 3));

    @Test
    void directSeekAndLinearPlaybackMatchTheReferenceState() {
        for (long target : List.of(0L, SECOND, 3 * SECOND, 4 * SECOND, 7 * SECOND,
                10 * SECOND, 15 * SECOND, 19 * SECOND)) {
            String expected = referenceStateAt(target);
            assertEquals(expected, linearStateAt(target), "linear at " + target);
            assertEquals(expected, seekStateAt(target), "direct seek at " + target);
        }
    }

    @Test
    void backwardSeekMatchesTheReferenceState() {
        AtomicLong nowNanos = new AtomicLong();
        ClientStateProbe probe = new ClientStateProbe();
        PlaybackTimeline timeline = timeline(probe, nowNanos);
        timeline.prepare().toCompletableFuture().join();
        timeline.seekTo(Duration.ofSeconds(10L)).toCompletableFuture().join();

        timeline.seekTo(Duration.ofSeconds(2L)).toCompletableFuture().join();

        assertEquals(referenceStateAt(2 * SECOND), probe.stateHash());
        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void incrementalSeekWithoutFramesDoesNotChangeTheState() {
        AtomicLong nowNanos = new AtomicLong();
        ClientStateProbe probe = new ClientStateProbe();
        PlaybackTimeline timeline = timeline(probe, nowNanos);
        timeline.prepare().toCompletableFuture().join();
        timeline.seekTo(Duration.ofSeconds(7L)).toCompletableFuture().join();

        timeline.seekTo(Duration.ofSeconds(8L)).toCompletableFuture().join();

        assertEquals(referenceStateAt(8 * SECOND), probe.stateHash());
        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void restartThenForwardSeekMatchesTheReferenceState() {
        AtomicLong nowNanos = new AtomicLong();
        ClientStateProbe probe = new ClientStateProbe();
        PlaybackTimeline timeline = timeline(probe, nowNanos);
        timeline.prepare().toCompletableFuture().join();
        timeline.seekTo(Duration.ofSeconds(10L)).toCompletableFuture().join();

        timeline.restart().toCompletableFuture().join();
        assertEquals(referenceStateAt(0L), probe.stateHash());

        timeline.seekTo(Duration.ofSeconds(5L)).toCompletableFuture().join();
        assertEquals(referenceStateAt(5 * SECOND), probe.stateHash());
        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void tenRandomSeeksMatchTheReferenceState() {
        AtomicLong nowNanos = new AtomicLong();
        ClientStateProbe probe = new ClientStateProbe();
        PlaybackTimeline timeline = timeline(probe, nowNanos);
        timeline.prepare().toCompletableFuture().join();
        Random random = new Random(21L);

        for (int step = 0; step < 10; step++) {
            long target = randomTarget(random);
            timeline.seekTo(Duration.ofNanos(target)).toCompletableFuture().join();
            assertEquals(referenceStateAt(target), probe.stateHash(), "step " + step);
        }
        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void twoHundredRandomSeeksMatchTheReferenceState() {
        AtomicLong nowNanos = new AtomicLong();
        ClientStateProbe probe = new ClientStateProbe();
        PlaybackTimeline timeline = timeline(probe, nowNanos);
        timeline.prepare().toCompletableFuture().join();
        Random random = new Random(210L);

        for (int step = 0; step < 200; step++) {
            long target = randomTarget(random);
            timeline.seekTo(Duration.ofNanos(target)).toCompletableFuture().join();
            assertEquals(referenceStateAt(target), probe.stateHash(), "step " + step);
        }
        timeline.closeAsync().toCompletableFuture().join();
    }

    private static long randomTarget(Random random) {
        return Math.floorMod(random.nextLong(), DURATION.toNanos());
    }

    private static String linearStateAt(long targetNanos) {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(
                DURATION.toNanos(),
                PlaybackSpeed.NORMAL,
                nowNanos::get);
        ClientStateProbe probe = new ClientStateProbe();
        probe.rebuild(CHECKPOINT, new ShownPosition(0L, FrameCursor.afterAllAt(0L)));
        PacketScheduler scheduler = new PacketScheduler(
                clock,
                new PathData(),
                probe,
                new NoopSchedulerListener());
        clock.play(0L);

        scheduler.runOnce(targetNanos);

        return probe.stateHash();
    }

    private static String seekStateAt(long targetNanos) {
        AtomicLong nowNanos = new AtomicLong();
        ClientStateProbe probe = new ClientStateProbe();
        PlaybackTimeline timeline = timeline(probe, nowNanos);
        timeline.prepare().toCompletableFuture().join();
        timeline.seekTo(Duration.ofNanos(targetNanos)).toCompletableFuture().join();
        String hash = probe.stateHash();
        timeline.closeAsync().toCompletableFuture().join();
        return hash;
    }

    private static String referenceStateAt(long targetNanos) {
        ClientStateProbe reference = new ClientStateProbe();
        CHECKPOINT.forEach(reference::send);
        DELTAS.stream()
                .filter(frame -> frame.elapsedNanos() <= targetNanos)
                .forEach(reference::send);
        return reference.stateHash();
    }

    private static PlaybackTimeline timeline(ClientStateProbe probe, AtomicLong nowNanos) {
        return new PlaybackTimeline(
                DURATION,
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                new PathData(),
                probe,
                PlaybackBufferOptions.builder().build(),
                Runnable::run,
                nowNanos::get);
    }

    private static final class NoopSchedulerListener implements PacketScheduler.Listener {
        @Override
        public void onBuffering(dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver.BufferingCause cause) {
        }

        @Override
        public void onBufferReady() {
        }

        @Override
        public boolean shouldContinueBuffering() {
            return true;
        }

        @Override
        public void onEnded() {
        }

        @Override
        public void onFailure(Throwable failure) {
            throw new AssertionError(failure);
        }
    }

    private static final class PathData implements PlaybackTimeline.PlaybackData {

        @Override
        public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position,
                PlaybackSpeed speed,
                PrefetchPlanner.Direction direction) {
            return CompletableFuture.completedFuture(progress(position));
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> checkpointFrames(BarrierTimeline.Barrier point) {
            return CompletableFuture.completedFuture(CHECKPOINT);
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesBetween(
                Duration startInclusive,
                Duration endExclusive) {
            long startNanos = startInclusive.toNanos();
            long endNanos = endExclusive.toNanos();
            return CompletableFuture.completedFuture(DELTAS.stream()
                    .filter(frame -> frame.elapsedNanos() >= startNanos)
                    .filter(frame -> frame.elapsedNanos() < endNanos)
                    .toList());
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesAfter(
                BarrierTimeline.Barrier checkpoint,
                Duration endExclusive) {
            long endNanos = endExclusive.toNanos();
            return CompletableFuture.completedFuture(DELTAS.stream()
                    .filter(frame -> frame.elapsedNanos() < endNanos)
                    .toList());
        }

        @Override
        public PlaybackTimeline.BufferProgress progress(Duration position) {
            return new PlaybackTimeline.BufferProgress(
                    Duration.ZERO,
                    DURATION,
                    true);
        }

        @Override
        public void close() {
        }
    }
}
