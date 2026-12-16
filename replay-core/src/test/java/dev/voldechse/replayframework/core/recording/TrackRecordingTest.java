package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackKind;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TrackRecordingTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";

    @Test
    void routesFramesToTheTrackOfTheirWorld(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, Optional.of(OVERWORLD), false));
        queue.enqueue(packet(20L, 1, Optional.of(NETHER), false));
        queue.enqueue(packet(30L, 2, Optional.of(OVERWORLD), true));
        queue.enqueue(packet(40L, 3, Optional.of(OVERWORLD), false));
        queue.closeForEnqueue();
        ReplayCheckpoint initial = new ReplayCheckpoint(0, 0L, List.of(
                new RawPacketFrame(0L, 0L, 0, PacketPhase.PLAY, 9, PacketPayload.copyOf(new byte[] {1}), Optional.of(OVERWORLD)),
                new RawPacketFrame(0L, 0L, 1, PacketPhase.PLAY, 8, PacketPayload.copyOf(new byte[] {2}))));

        RecordingSegmentAppender appender = appender(workspace, queue, initial);
        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();

        List<TrackWriter.TrackArtifacts> tracks = artifacts.tracks();
        assertEquals(List.of(TrackKind.GLOBAL, TrackKind.WORLD, TrackKind.WORLD),
                tracks.stream().map(track -> track.descriptor().kind()).toList());
        assertEquals(Optional.of(OVERWORLD), tracks.get(1).descriptor().world());
        assertEquals(Optional.of(NETHER), tracks.get(2).descriptor().world());

        assertEquals(List.of(2), sequences(tracks.get(0)));
        assertEquals(List.of(0, 3), sequences(tracks.get(1)));
        assertEquals(List.of(1), sequences(tracks.get(2)));
        assertEquals(3L, artifacts.segmentCount());
        assertEquals(1L, artifacts.checkpointCount());
    }

    @Test
    void splitsCheckpointsByTrackAndGivesALateTrackAnAnchorWithoutAFile(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(20L, 0, Optional.of(NETHER), false));
        queue.closeForEnqueue();
        ReplayCheckpoint initial = new ReplayCheckpoint(0, 0L, List.of(
                new RawPacketFrame(0L, 0L, 0, PacketPhase.PLAY, 9, PacketPayload.copyOf(new byte[] {1}), Optional.of(OVERWORLD)),
                new RawPacketFrame(0L, 0L, 1, PacketPhase.PLAY, 8, PacketPayload.copyOf(new byte[] {2}))));

        RecordingSegmentAppender appender = appender(workspace, queue, initial);
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        assertEquals(List.of(1), checkpointSequences(tracks.get(0)));
        assertEquals(List.of(0), checkpointSequences(tracks.get(1)));
        // The nether track has nothing at the first barrier: an anchor, but no file.
        assertEquals(List.of(), List.copyOf(tracks.get(2).checkpointFiles().keySet()));
        for (TrackWriter.TrackArtifacts track : tracks) {
            assertEquals(1, track.index().points().getFirst().checkpointOrdinal() + 1);
            assertEquals(0L, track.index().points().getFirst().elapsedNanos());
            assertEquals(track.checkpointFiles().containsKey(0), track.index().points().getFirst().checkpointStored());
            for (Path file : track.checkpointFiles().values()) {
                assertTrue(file.startsWith(workspace.toRealPath().resolve(track.descriptor().directory())));
            }
        }
    }

    @Test
    void writesNoCheckpointFileForABarrierWithoutContent(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, Optional.of(OVERWORLD), false));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(
                workspace, queue, new ReplayCheckpoint(0, 0L, List.of()));
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        for (TrackWriter.TrackArtifacts track : tracks) {
            assertEquals(List.of(), List.copyOf(track.checkpointFiles().keySet()));
            assertEquals(1, track.index().points().size());
            assertEquals(false, track.index().points().getFirst().checkpointStored());
        }
        try (var files = java.nio.file.Files.walk(workspace)) {
            assertEquals(List.of(), files.filter(path -> path.toString().endsWith(".checkpoint")).toList());
        }
    }

    @Test
    void indexesEverySegmentWithItsWindowAndNoFrame(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1 << 20);
        for (int sequence = 0; sequence < 200; sequence++) {
            queue.enqueue(packet(10L + sequence, sequence, Optional.of(OVERWORLD), false));
        }
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(
                workspace, queue, new ReplayCheckpoint(0, 0L, List.of()), 0L, 256);
        appender.runWriterLoop();
        TrackWriter.TrackArtifacts world = appender.finishForFinalization().tracks().stream()
                .filter(track -> track.descriptor().kind() == TrackKind.WORLD)
                .findFirst()
                .orElseThrow();

        assertTrue(world.segmentFiles().size() > 3, "the segment limit rotates the track");
        assertEquals(1, world.index().points().size(), "one anchor for the one barrier, none per frame");
        assertEquals(world.segmentFiles().size(), world.index().segments().size());
        for (int ordinal = 0; ordinal < world.segmentFiles().size(); ordinal++) {
            var decoded = new ReplaySegmentReader().read(world.segmentFiles().get(ordinal), world.descriptor());
            var window = world.index().segments().get(ordinal);
            assertEquals(decoded.header().startElapsedNanos(), window.startNanos());
            assertEquals(decoded.header().endElapsedNanos(), window.endNanos());
            assertEquals(decoded.header().frameCount(), window.frameCount());
        }
    }

    @Test
    void leavesOutAPacketCapturedBeforeTheRecordingStarted(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(900L, 0, Optional.of(OVERWORLD), false));
        queue.enqueue(packet(1_100L, 1, Optional.of(OVERWORLD), false));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(
                workspace, queue, new ReplayCheckpoint(0, 0L, List.of()), 1_000L);
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        assertEquals(List.of(1), sequences(tracks.stream()
                .filter(track -> track.descriptor().kind() == TrackKind.WORLD)
                .findFirst()
                .orElseThrow()));
    }

    @Test
    void keepsTheStateOfASubjectInItsOwnTrackWithoutAWorld(@TempDir Path workspace) throws Exception {
        TrackSubject alex = TrackSubject.player(java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a"));
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, Optional.of(OVERWORLD), false));
        CaptureContext state = new CaptureContext(
                Optional.empty(), Optional.of(Key.key(OVERWORLD)), Optional.empty(), Optional.empty(), Optional.empty())
                .withSubject(new CaptureSubject(alex, "Alex"));
        queue.enqueue(new CaptureBridge.CapturePacket(20L, 1L, 1, PacketPhase.PLAY, 2, PacketPayload.copyOf(new byte[] {9}), state));
        queue.enqueue(new CaptureBridge.CapturePacket(30L, 1L, 2, PacketPhase.PLAY, 2, PacketPayload.copyOf(new byte[] {8}), state));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue, new ReplayCheckpoint(0, 0L, List.of()));
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        TrackWriter.TrackArtifacts stateTrack = tracks.stream()
                .filter(track -> track.descriptor().kind() == TrackKind.STATE)
                .findFirst()
                .orElseThrow();
        assertEquals(Optional.of(alex), stateTrack.descriptor().subject());
        assertEquals("Alex", stateTrack.descriptor().label());
        assertEquals(List.of(1, 2), sequences(stateTrack));
        assertEquals(List.of(0), sequences(tracks.stream()
                .filter(track -> track.descriptor().kind() == TrackKind.WORLD)
                .findFirst()
                .orElseThrow()));
        assertEquals(new SeekPoint(0L, 0, 0, 0L, false), stateTrack.index().points().getFirst());
    }

    @Test
    void keepsBlockStateInTheBlockStateTrackOfItsWorld(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, Optional.of(OVERWORLD), false));
        CaptureContext chest = new CaptureContext(
                Optional.empty(), Optional.of(Key.key(OVERWORLD)), Optional.empty(), Optional.empty(), Optional.empty())
                .asBlockState();
        queue.enqueue(new CaptureBridge.CapturePacket(20L, 1L, 1, PacketPhase.PLAY, 6, PacketPayload.copyOf(new byte[] {9}), chest));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue, new ReplayCheckpoint(0, 0L, List.of()));
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        TrackWriter.TrackArtifacts blockTrack = tracks.stream()
                .filter(track -> track.descriptor().kind() == TrackKind.BLOCK_STATE)
                .findFirst()
                .orElseThrow();
        assertEquals(Optional.of(OVERWORLD), blockTrack.descriptor().world());
        assertEquals(List.of(1), sequences(blockTrack));
        assertEquals(List.of(0), sequences(tracks.stream()
                .filter(track -> track.descriptor().kind() == TrackKind.WORLD)
                .findFirst()
                .orElseThrow()));
        assertEquals(new SeekPoint(0L, 0, 0, 0L, false), blockTrack.index().points().getFirst());
    }

    private static List<Integer> sequences(TrackWriter.TrackArtifacts track) throws Exception {
        List<Integer> sequences = new ArrayList<>();
        for (Path segment : track.segmentFiles()) {
            for (RawPacketFrame frame : new ReplaySegmentReader().read(segment, track.descriptor()).frames()) {
                assertEquals(track.descriptor().frameWorld(), frame.world());
                sequences.add(frame.sequence());
            }
        }
        return sequences;
    }

    private static List<Integer> checkpointSequences(TrackWriter.TrackArtifacts track) throws Exception {
        return new ReplayCheckpointReader()
                .read(track.checkpointFiles().get(0), track.descriptor())
                .initializationFrames().stream()
                .map(RawPacketFrame::sequence)
                .toList();
    }

    private static CaptureBridge.CapturePacket packet(
            long time, int sequence, Optional<String> world, boolean worldWide) {
        CaptureContext context = new CaptureContext(
                Optional.empty(), world.map(Key::key), Optional.empty(), Optional.empty(), Optional.empty());
        if (worldWide) {
            context = context.asWorldWide();
        }
        return new CaptureBridge.CapturePacket(time, 1L, sequence, PacketPhase.PLAY, 1, PacketPayload.copyOf(new byte[] {7}), context);
    }

    private static RecordingSegmentAppender appender(
            Path workspace, SessionPacketQueue queue, ReplayCheckpoint initial) {
        return appender(workspace, queue, initial, 0L);
    }

    private static RecordingSegmentAppender appender(
            Path workspace, SessionPacketQueue queue, ReplayCheckpoint initial, long recordingStart) {
        return appender(workspace, queue, initial, recordingStart, 1024);
    }

    private static RecordingSegmentAppender appender(
            Path workspace, SessionPacketQueue queue, ReplayCheckpoint initial, long recordingStart,
            long maxSegmentBytes) {
        CheckpointEncoder encoder = request -> CompletableFuture.completedFuture(
                new ReplayCheckpoint(0, request.elapsedNanos(), List.of()));
        CheckpointScheduler scheduler = new CheckpointScheduler(
                Duration.ofHours(1),
                encoder,
                RecordingScope.builder().build(),
                (elapsedNanos, serverTick, kind) -> new CheckpointEncoder.CheckpointRequest(
                        RecordingScope.builder().build(), elapsedNanos, serverTick, kind));
        return new RecordingSegmentAppender(
                workspace,
                "test-adapter",
                recordingStart,
                queue,
                initial,
                ReplayBudget.builder().maxSegmentBytes(maxSegmentBytes).build(),
                scheduler,
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                },
                artifacts -> {
                },
                TestWorldDimensions.ANY);
    }
}
