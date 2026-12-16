package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.TestContexts;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.time.Duration;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RecordingBudgetAndRotationTest {

    private static final TrackDescriptor GLOBAL = TrackDescriptor.global(0);

    @Test
    void selectsTheFirstMatchingSessionBudgetAfterTheCompleteUnit() {
        ReplayBudget budget = ReplayBudget.builder()
                .maxSegmentBytes(64)
                .maxDuration(Duration.ofNanos(10))
                .maxTotalBytes(3)
                .maxPackets(1)
                .maxSegments(1)
                .build();
        RecordingBudgetTracker tracker = new RecordingBudgetTracker(budget);

        RawPacketFrame frame = frame(10L, new byte[] {1, 2, 3});
        RecordingBudgetTracker.BudgetObservation observation =
                tracker.afterFrame(frame, RecordingBudgetTracker.UnitKind.DELTA_FRAME);

        assertEquals(Optional.of(ReplayCompletionReason.DURATION_LIMIT),
                observation.completionReason());
        assertEquals(3L, observation.snapshot().payloadBytes());
        assertEquals(1L, observation.snapshot().packetCount());
        assertTrue(tracker.stopRequested());
    }

    @Test
    void segmentLimitIsSelectedWhenTheLastSegmentIsOpened() {
        ReplayBudget budget = ReplayBudget.builder()
                .maxSegmentBytes(64)
                .maxSegments(2)
                .build();
        RecordingBudgetTracker tracker = new RecordingBudgetTracker(budget);

        tracker.afterSegmentOpened(1L);
        RecordingBudgetTracker.BudgetObservation observation = tracker.afterSegmentOpened(2L);

        assertEquals(Optional.of(ReplayCompletionReason.SEGMENT_LIMIT),
                observation.completionReason());
        assertEquals(2L, observation.snapshot().openedSegmentCount());
    }

    @Test
    void rotatesWithoutDroppingFramesAndIndexesEverySegment(@TempDir Path workspace)
            throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(0L, 0, new byte[] {1, 2, 3, 4}));
        queue.enqueue(packet(1L, 1, new byte[] {5, 6, 7, 8}));
        queue.enqueue(packet(2L, 2, new byte[] {9, 10, 11, 12}));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(
                workspace,
                queue,
                ReplayBudget.builder().maxSegmentBytes(18).build(),
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                });
        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();

        List<RawPacketFrame> frames = new ArrayList<>();
        ReplaySegmentReader reader = new ReplaySegmentReader();
        for (Path segment : artifacts.tracks().getFirst().segmentFiles()) {
            frames.addAll(reader.read(segment, GLOBAL).frames());
        }
        assertEquals(3, frames.size());
        assertEquals(List.of(0, 1, 2), frames.stream().map(RawPacketFrame::sequence).toList());
        TrackWriter.TrackArtifacts track = artifacts.tracks().getFirst();
        // The initial checkpoint is empty: its barrier is an anchor, not a file.
        assertEquals(0, track.checkpointFiles().size());
        assertEquals(List.of(false), track.index().points().stream().map(point -> point.checkpointStored()).toList());
        assertEquals(track.segmentFiles().size(), track.index().segments().size());
        assertTrue(track.segmentFiles().size() > 1, "the segment limit rotated");
    }

    @Test
    void drainsPacketsAcceptedBeforeTheBudgetStop(@TempDir Path workspace) {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(0L, 0, new byte[] {1}));
        queue.enqueue(packet(1L, 1, new byte[] {2}));
        queue.closeForEnqueue();
        List<ReplayCompletionReason> reasons = new ArrayList<>();

        RecordingSegmentAppender appender = appender(
                workspace,
                queue,
                ReplayBudget.builder().maxSegmentBytes(128).maxPackets(1).build(),
                reasons::add,
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                });
        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();

        assertEquals(List.of(ReplayCompletionReason.PACKET_LIMIT), reasons);
        assertEquals(2L, artifacts.packetCount());
    }

    @Test
    void aRecordingThatEndsDoesNotWaitForeverForACheckpointTheServerCannotTake(@TempDir Path workspace)
            throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 10, new byte[] {1}));
        queue.closeForEnqueue();
        // The capture needs the server thread; a server that is shutting down never answers.
        CheckpointEncoder encoder = request -> new java.util.concurrent.CompletableFuture<>();
        var scope = dev.voldechse.replayframework.api.recording.RecordingScope.builder().build();
        CheckpointScheduler scheduler = new CheckpointScheduler(
                Duration.ofNanos(10),
                encoder,
                scope,
                (elapsedNanos, serverTick, kind) -> new CheckpointEncoder.CheckpointRequest(
                        scope, elapsedNanos, serverTick, kind));
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace,
                "test-adapter",
                0L,
                queue,
                new ReplayCheckpoint(0, 0L, List.of()),
                ReplayBudget.builder().maxSegmentBytes(1024).build(),
                scheduler,
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                },
                artifacts -> {
                },
                TestWorldDimensions.ANY);

        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();

        assertEquals(1L, artifacts.checkpointCount(), "only the initial barrier");
        assertEquals(1L, artifacts.packetCount(), "the queued packet is still written");
    }

    @Test
    void persistsPeriodicCheckpointWithCoreOwnedOrdinal(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 10, new byte[] {1}));
        queue.closeForEnqueue();

        CheckpointEncoder encoder = request -> java.util.concurrent.CompletableFuture.completedFuture(
                new ReplayCheckpoint(
                        1,
                        request.elapsedNanos(),
                        List.of(new RawPacketFrame(
                                request.elapsedNanos(), request.serverTick(), 0,
                                PacketPhase.PLAY, 2, PacketPayload.copyOf(new byte[] {9})))));
        CheckpointScheduler scheduler = new CheckpointScheduler(
                Duration.ofNanos(10),
                encoder,
                dev.voldechse.replayframework.api.recording.RecordingScope.builder().build(),
                (elapsedNanos, serverTick, kind) -> new CheckpointEncoder.CheckpointRequest(
                        dev.voldechse.replayframework.api.recording.RecordingScope.builder().build(),
                        elapsedNanos, serverTick, kind));
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace,
                "test-adapter",
                0L,
                queue,
                new ReplayCheckpoint(0, 0L, List.of()),
                ReplayBudget.builder().maxSegmentBytes(1).build(),
                scheduler,
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                },
                artifacts -> {
                },
                TestWorldDimensions.ANY);

        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();

        assertEquals(2L, artifacts.checkpointCount());
        assertEquals(2L, artifacts.packetCount());
        TrackWriter.TrackArtifacts track = artifacts.tracks().getFirst();
        assertEquals(2, track.index().points().size());
        // The initial barrier had no content, so only the periodic one has a file.
        assertEquals(List.of(1), List.copyOf(track.checkpointFiles().keySet()));
        assertEquals(1, new ReplayCheckpointReader().read(track.checkpointFiles().get(1), GLOBAL).ordinal());
        assertEquals(List.of(false, true),
                track.index().points().stream().map(point -> point.checkpointStored()).toList());
    }

    @Test
    void advancesDeltasToTheActualCheckpointCaptureBarrier(@TempDir Path workspace)
            throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(new CaptureBridge.CapturePacket(
                10L, 10L, 0, PacketPhase.PLAY, 1, PacketPayload.copyOf(new byte[] {1}), TestContexts.plain()));
        queue.enqueue(new CaptureBridge.CapturePacket(
                12L, 12L, 0, PacketPhase.PLAY, 1, PacketPayload.copyOf(new byte[] {2}), TestContexts.plain()));
        queue.enqueue(new CaptureBridge.CapturePacket(
                18L, 18L, 0, PacketPhase.PLAY, 1, PacketPayload.copyOf(new byte[] {3}), TestContexts.plain()));
        queue.closeForEnqueue();

        CheckpointEncoder encoder = new CheckpointEncoder() {
            @Override
            public java.util.concurrent.CompletionStage<ReplayCheckpoint> encode(
                    CheckpointRequest request) {
                return java.util.concurrent.CompletableFuture.completedFuture(
                        new ReplayCheckpoint(1, request.elapsedNanos(), List.of()));
            }

            @Override
            public java.util.concurrent.CompletionStage<CheckpointCapture> capture(
                    CheckpointRequest request) {
                return java.util.concurrent.CompletableFuture.completedFuture(
                        new CheckpointCapture(
                                new CapturePoint(15L, 15L, 0),
                                List.of(new RawPacketFrame(
                                        15L, 15L, 0, PacketPhase.PLAY, 2,
                                        PacketPayload.copyOf(new byte[] {9})))));
            }
        };
        var scope = dev.voldechse.replayframework.api.recording.RecordingScope.builder().build();
        CheckpointScheduler scheduler = new CheckpointScheduler(
                Duration.ofNanos(10),
                encoder,
                scope,
                (elapsedNanos, serverTick, kind) -> new CheckpointEncoder.CheckpointRequest(
                        scope, elapsedNanos, serverTick, kind, 0L));
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace,
                "test-adapter",
                0L,
                queue,
                new ReplayCheckpoint(0, 0L, List.of()),
                ReplayBudget.builder().maxSegmentBytes(1024).build(),
                scheduler,
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                },
                artifacts -> {
                },
                TestWorldDimensions.ANY);

        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();
        ReplayCheckpoint checkpoint = new ReplayCheckpointReader()
                .read(artifacts.tracks().getFirst().checkpointFiles().get(1), GLOBAL);
        assertEquals(15L, checkpoint.elapsedNanos());

        var track = artifacts.tracks().getFirst();
        var anchor = track.index().points().get(1);
        assertEquals(15L, anchor.elapsedNanos());
        assertTrue(anchor.checkpointStored());
        // The barrier lies between the frames at 12 and 18, so the anchor is
        // after the first two frames of the segment and before the third.
        assertEquals(0, anchor.segmentOrdinal());
        assertTrue(anchor.frameOffset() > 0L);
        assertEquals(3L, track.index().segments().getFirst().frameCount());
    }

    @Test
    void keepsAnOversizedSinglePayloadIntact(@TempDir Path workspace) throws Exception {
        byte[] payload = new byte[128];
        for (int index = 0; index < payload.length; index++) {
            payload[index] = (byte) index;
        }
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(0L, 0, payload));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(
                workspace,
                queue,
                ReplayBudget.builder().maxSegmentBytes(1).build(),
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                });
        appender.runWriterLoop();

        RawPacketFrame decoded = new ReplaySegmentReader()
                .read(appender.finishForFinalization().tracks().getFirst().segmentFiles().get(0), GLOBAL)
                .frames().get(0);
        assertArrayEquals(payload, decoded.payload().toByteArray());
    }

    @Test
    void startsTheWriterExactlyOnceOnAVirtualThread(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.closeForEnqueue();
        RecordingSegmentAppender appender = appender(
                workspace,
                queue,
                ReplayBudget.builder().maxSegmentBytes(128).build(),
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                });

        Thread writer = appender.startWriter();
        writer.join();

        assertEquals(1L, appender.finishForFinalization().checkpointCount());
    }

    private static RecordingSegmentAppender appender(
            Path workspace,
            SessionPacketQueue queue,
            ReplayBudget budget,
            java.util.function.Consumer<ReplayCompletionReason> budgetStop,
            java.util.function.BiConsumer<ReplayFailureCode, Throwable> failure) {
        CheckpointEncoder encoder = request -> java.util.concurrent.CompletableFuture.completedFuture(
                new ReplayCheckpoint(0, request.elapsedNanos(), List.of()));
        CheckpointScheduler scheduler = new CheckpointScheduler(
                Duration.ofHours(1),
                encoder,
                dev.voldechse.replayframework.api.recording.RecordingScope.builder().build(),
                (elapsedNanos, serverTick, kind) -> new CheckpointEncoder.CheckpointRequest(
                        dev.voldechse.replayframework.api.recording.RecordingScope.builder().build(),
                        elapsedNanos,
                        serverTick,
                        kind));
        return new RecordingSegmentAppender(
                workspace,
                "test-adapter",
                0L,
                queue,
                new ReplayCheckpoint(0, 0L, List.of()),
                budget,
                scheduler,
                budgetStop,
                failure,
                artifacts -> {
                },
                TestWorldDimensions.ANY);
    }

    private static CaptureBridge.CapturePacket packet(long captureTimeNanos, int sequence, byte[] payload) {
        return new CaptureBridge.CapturePacket(
                captureTimeNanos, sequence, sequence,
                PacketPhase.PLAY, 1, PacketPayload.copyOf(payload), TestContexts.plain());
    }

    private static RawPacketFrame frame(long elapsedNanos, byte[] payload) {
        return new RawPacketFrame(elapsedNanos, 1L, 0, PacketPhase.PLAY, 1, PacketPayload.copyOf(payload));
    }

}
