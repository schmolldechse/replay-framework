package dev.voldechse.replayframework.core.recording.writer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.capture.TestEvents;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult.Contribution;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.recording.track.TestWorldDimensions;
import dev.voldechse.replayframework.core.recording.track.TrackWriter;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A checkpoint is taken over a window: the frames the recording captured
 * meanwhile are part of the stream and of the checkpoint, so the checkpoint
 * describes the state where its window closes.
 */
class CheckpointWindowTest {

    private static final String OVERWORLD = "minecraft:overworld";

    @Test
    void aBarrierFoldsTheFramesOfItsWindowIntoTheCheckpointAndKeepsThemInTheStream(
            @TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(5L, 1));
        queue.enqueue(packet(12L, 2)); // due: the barrier is requested after this one
        queue.enqueue(packet(14L, 3)); // after the opening point: in the window
        queue.enqueue(packet(16L, 4)); // in the window
        queue.enqueue(packet(30L, 5)); // after the closing point
        BarrierCheckpointResult periodic = new BarrierCheckpointResult(
                new CapturePoint(13L, 1L, 0),
                new CapturePoint(20L, 7L, 0),
                List.of(Contribution.whole(new TrackTarget.World(OVERWORLD), List.of(snapshot(9)))));

        TrackWriter.TrackArtifacts track = overworld(record(
                workspace, queue, 0L, CheckpointCaptures.first(), periodic, new AtomicLong()));

        assertEquals(List.of(1, 2, 3, 4, 5), streamSequences(track));
        ReplayCheckpoint checkpoint = new ReplayCheckpointReader().read(track.checkpointFiles().get(1));
        assertEquals(List.of(9), payloads(checkpoint.state().getFirst().frames()));
        assertEquals(List.of(3, 4), payloads(checkpoint.window()), "what was captured while the state was read");
        assertEquals(List.of(1L, 3L), checkpoint.window().stream().map(RawPacketFrame::elapsedNanos).toList(),
                "timed from the opening of the window");
        assertEquals(List.of(3, 4), checkpoint.window().stream().map(RawPacketFrame::sequence).toList(),
                "their capture order holds across tracks");
        assertTrue(track.index().points().get(1).checkpointStored());
    }

    @Test
    void theFirstBarrierStartsTheRecordingWhereItsWindowCloses(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(40L, 1)); // before the window opened: not part of the recording
        queue.enqueue(packet(80L, 2)); // in the window: part of the checkpoint only
        queue.enqueue(packet(150L, 3)); // after the window: the stream starts here
        BarrierCheckpointResult first = new BarrierCheckpointResult(
                new CapturePoint(50L, 1L, 0),
                new CapturePoint(100L, 5L, 0),
                List.of(Contribution.whole(new TrackTarget.World(OVERWORLD), List.of(snapshot(9)))));
        AtomicLong started = new AtomicLong(Long.MIN_VALUE);

        RecordingSegmentAppender.RecordingArtifacts artifacts = record(
                workspace, queue, 0L, first, CheckpointCaptures.at(200L, 6L, List.of()), started);
        TrackWriter.TrackArtifacts track = overworld(artifacts);

        assertEquals(100L, started.get(), "replay time zero is where the window closed");
        assertEquals(List.of(3), streamSequences(track));
        ReplayCheckpoint checkpoint = new ReplayCheckpointReader().read(track.checkpointFiles().get(0));
        assertEquals(List.of(9, 2), payloads(checkpoint.frames()));
        assertEquals(50L, streamFrames(track).getFirst().elapsedNanos(), "later frames count from the start");
        assertEquals(BarrierTimeline.ofTimes(List.of(0L, 100L)), artifacts.barriers(),
                "a later barrier is timed from the start the first checkpoint decided");
    }

    @Test
    void aCheckpointAfterTheLastFrameIsStillPartOfTheReplay(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024, () -> 35L);
        queue.enqueue(packet(12L, 1)); // due, and nothing happens in the scene after it

        RecordingSegmentAppender.RecordingArtifacts artifacts = record(
                workspace, queue, 0L, CheckpointCaptures.first(),
                CheckpointCaptures.at(20L, 7L, List.of()), new AtomicLong());

        assertEquals(35L, artifacts.durationNanos(), "it lasts until its end, not until its last frame");
        assertEquals(BarrierTimeline.ofTimes(List.of(0L, 20L)), artifacts.barriers());
        List<TrackSpec> tracks = artifacts.tracks().stream().map(TrackWriter.TrackArtifacts::spec).toList();
        assertDoesNotThrow(() -> ReplayManifest.of(
                UUID.randomUUID().toString(), "test-adapter", 0, StubReplayPackets.NO_NUMBERS, 0,
                artifacts.durationNanos(), artifacts.barriers(), tracks,
                tracks.stream().map(track -> new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, track.directory() + "/index.bin", 1L, "0".repeat(64)))
                        .toList()));
    }

    @ParameterizedTest
    @CsvSource({"29, 2", "30, 2", "31, 1"})
    void aCheckpointIsKeptIfItsWindowClosedBeforeTheEnd(long closing, long barriers, @TempDir Path workspace) {
        assertEquals(barriers, endedDuringACheckpoint(workspace, CompletableFuture.completedFuture(
                CheckpointCaptures.at(closing, 7L, List.of()))).checkpointCount());
    }

    /** The adapter cannot finish a checkpoint while the server shuts down. The recording is complete without it. */
    @Test
    void aCheckpointThatFailsAfterTheEndDoesNotFailTheRecording(@TempDir Path workspace) {
        RecordingSegmentAppender.RecordingArtifacts artifacts = endedDuringACheckpoint(
                workspace, CompletableFuture.failedFuture(new IllegalStateException("the snapshotter is closed")));

        assertEquals(1L, artifacts.checkpointCount());
        assertEquals(2L, artifacts.packetCount(), "what was captured before the end is written");
    }

    /** A recording that ends at 30, while the checkpoint requested at 12 is being taken. The next is due at 20. */
    private static RecordingSegmentAppender.RecordingArtifacts endedDuringACheckpoint(
            Path workspace, CompletableFuture<BarrierCheckpointResult> outcome) {
        SessionPacketQueue queue = new SessionPacketQueue(1024, () -> 30L);
        queue.enqueue(packet(12L, 1));
        queue.enqueue(packet(25L, 2));
        AtomicInteger captures = new AtomicInteger();
        RecordingSegmentAppender appender = appender(workspace, queue, 0L, request -> {
            if (captures.getAndIncrement() == 0) {
                return CompletableFuture.completedFuture(CheckpointCaptures.first());
            }
            queue.closeForEnqueue();
            return outcome;
        }, new AtomicLong());
        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();
        assertEquals(2, captures.get(), "none is requested after the end");
        assertEquals(30L, artifacts.durationNanos());
        return artifacts;
    }

    @Test
    void packetsWaitInTheQueueWhileACheckpointIsCapturedSoItsLimitStillHolds(@TempDir Path workspace)
            throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(12L, 1));
        CompletableFuture<BarrierCheckpointResult> pending = new CompletableFuture<>();
        AtomicInteger captures = new AtomicInteger();
        CheckpointEncoder encoder = request -> captures.getAndIncrement() == 0
                ? CompletableFuture.completedFuture(CheckpointCaptures.first())
                : pending;
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace, "test-adapter", 0L, queue,
                ReplayBudget.builder().maxSegmentBytes(1024).build(),
                CheckpointCaptures.scheduler(Duration.ofNanos(10), encoder),
                reason -> {
                },
                (code, cause) -> {
                },
                artifacts -> {
                },
                TestWorldDimensions.ANY,
                start -> {
                });
        Thread writer = appender.startWriter();
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (captures.get() < 2 && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(2, captures.get(), "the writer waits for the second checkpoint");

        int accepted = 0;
        boolean overflowed = false;
        for (int sequence = 2; sequence < 60 && !overflowed; sequence++) {
            try {
                queue.enqueue(packet(13L + sequence, sequence));
                accepted++;
                Thread.sleep(30); // slower than the writer could drain the queue into a buffer of its own
            } catch (SessionPacketQueue.QueueOverflowException overflow) {
                overflowed = true;
            }
        }

        assertTrue(overflowed, "what the writer has not written stays in the queue and fills it");
        assertTrue(accepted < 20, "after " + accepted + " packets");
        pending.complete(CheckpointCaptures.at(14L, 14L, List.of()));
        queue.closeForEnqueue();
        writer.join();
    }

    private static RecordingSegmentAppender.RecordingArtifacts record(
            Path workspace,
            SessionPacketQueue queue,
            long recordingStart,
            BarrierCheckpointResult first,
            BarrierCheckpointResult periodic,
            AtomicLong started) throws InterruptedException {
        RecordingSegmentAppender appender = appender(workspace, queue, recordingStart, CheckpointCaptures.encoder(
                first, periodic, CheckpointCaptures.at(1_000L, 99L, List.of())), started);
        CheckpointCaptures.runThenEnd(appender, queue);
        return appender.finishForFinalization();
    }

    private static RecordingSegmentAppender appender(
            Path workspace,
            SessionPacketQueue queue,
            long recordingStart,
            CheckpointEncoder encoder,
            AtomicLong started) {
        return new RecordingSegmentAppender(
                workspace,
                "test-adapter",
                recordingStart,
                queue,
                ReplayBudget.builder().maxSegmentBytes(1024).build(),
                CheckpointCaptures.scheduler(Duration.ofNanos(10), encoder),
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                },
                artifacts -> {
                },
                TestWorldDimensions.ANY,
                started::set);
    }

    private static TrackWriter.TrackArtifacts overworld(RecordingSegmentAppender.RecordingArtifacts artifacts) {
        return artifacts.tracks().stream()
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow();
    }

    private static List<RawPacketFrame> streamFrames(TrackWriter.TrackArtifacts track) throws Exception {
        List<RawPacketFrame> frames = new ArrayList<>();
        for (Path segment : track.segmentFiles()) {
            frames.addAll(new ReplaySegmentReader().read(segment).frames());
        }
        return frames;
    }

    private static List<Integer> streamSequences(TrackWriter.TrackArtifacts track) throws Exception {
        return streamFrames(track).stream().map(RawPacketFrame::sequence).toList();
    }

    private static List<Integer> payloads(List<RawPacketFrame> frames) {
        return frames.stream().map(frame -> (int) frame.payload().toByteArray()[0]).toList();
    }

    private static RawPacketFrame snapshot(int payload) {
        return RawPacketFrame.untimed(2, PacketPayload.copyOf(new byte[] {(byte) payload}));
    }

    private static CapturedPacket packet(long time, int sequence) {
        return TestEvents.packet(
                time, 1L, sequence, new TrackTarget.World(OVERWORLD), 1, new byte[] {(byte) sequence});
    }
}
