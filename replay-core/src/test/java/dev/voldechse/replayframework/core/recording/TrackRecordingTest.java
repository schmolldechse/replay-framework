package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.adapter.BarrierCheckpointResult;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.Presence;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
        assertEquals(List.of(TrackTypeId.GLOBAL, TrackTypeId.WORLD, TrackTypeId.WORLD),
                tracks.stream().map(track -> track.spec().type()).toList());
        assertEquals(OVERWORLD, ((WorldTrack) tracks.get(1).spec()).world());
        assertEquals(NETHER, ((WorldTrack) tracks.get(2).spec()).world());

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

        assertEquals(List.of(0), checkpointSequences(tracks.get(0)));
        assertEquals(List.of(0), checkpointSequences(tracks.get(1)));
        // The nether track has nothing at the first barrier: an anchor, but no file.
        assertEquals(List.of(), List.copyOf(tracks.get(2).checkpointFiles().keySet()));
        for (TrackWriter.TrackArtifacts track : tracks) {
            assertEquals(1, track.index().points().getFirst().checkpointOrdinal() + 1);
            assertEquals(0L, track.index().points().getFirst().elapsedNanos());
            assertEquals(track.checkpointFiles().containsKey(0), track.index().points().getFirst().checkpointStored());
            for (Path file : track.checkpointFiles().values()) {
                assertTrue(file.startsWith(workspace.toRealPath().resolve(track.spec().directory())));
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
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow();

        assertTrue(world.segmentFiles().size() > 3, "the segment limit rotates the track");
        assertEquals(1, world.index().points().size(), "one anchor for the one barrier, none per frame");
        assertEquals(world.segmentFiles().size(), world.index().segments().size());
        for (int ordinal = 0; ordinal < world.segmentFiles().size(); ordinal++) {
            var decoded = new ReplaySegmentReader().read(world.segmentFiles().get(ordinal), world.spec());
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
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow()));
    }

    @Test
    void keepsTheStateOfASubjectInItsOwnTrackWithoutAWorld(@TempDir Path workspace) throws Exception {
        TrackSubject alex = TrackSubject.player(java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a"));
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, Optional.of(OVERWORLD), false));
        CaptureContext state = new CaptureContext(
                Optional.empty(), Optional.of(Key.key(OVERWORLD)), Optional.empty())
                .withSubject(new CaptureSubject(alex, "Alex"));
        queue.enqueue(new CaptureBridge.CapturePacket(20L, 1L, 1, PacketPhase.PLAY, 2, PacketPayload.copyOf(new byte[] {9}), state));
        queue.enqueue(new CaptureBridge.CapturePacket(30L, 1L, 2, PacketPhase.PLAY, 2, PacketPayload.copyOf(new byte[] {8}), state));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue, new ReplayCheckpoint(0, 0L, List.of()));
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        TrackWriter.TrackArtifacts stateTrack = tracks.stream()
                .filter(track -> track.spec() instanceof SubjectStateTrack)
                .findFirst()
                .orElseThrow();
        SubjectStateTrack stateSpec = (SubjectStateTrack) stateTrack.spec();
        assertEquals(alex, stateSpec.subject().id());
        assertEquals("Alex", stateSpec.subject().name());
        assertEquals(List.of(1, 2), sequences(stateTrack));
        assertEquals(List.of(0), sequences(tracks.stream()
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow()));
        assertEquals(new SeekPoint(0L, 0, 0, 0L, false), stateTrack.index().points().getFirst());
    }

    @Test
    void notesWhenASubjectEnteredTheRecordingAndLeftIt(@TempDir Path workspace) throws Exception {
        CaptureSubject alex = new CaptureSubject(
                TrackSubject.player(java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a")), "Alex");
        java.util.UUID observation = java.util.UUID.randomUUID();
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(presence(20L, 0, alex, true, observation));
        queue.enqueue(state(25L, 1, alex, observation));
        queue.enqueue(presence(30L, 2, alex, false, observation));
        queue.enqueue(presence(30L, 3, alex, false, observation));
        queue.enqueue(presence(40L, 4, alex, true, observation));
        queue.enqueue(state(45L, 5, alex, observation));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue, new ReplayCheckpoint(0, 0L, List.of()));
        appender.runWriterLoop();
        TrackWriter.TrackArtifacts stateTrack = appender.finishForFinalization().tracks().stream()
                .filter(track -> track.spec() instanceof SubjectStateTrack)
                .findFirst()
                .orElseThrow();

        // The events are no frames; the second leave changes nothing; the last stretch is open.
        assertEquals(List.of(1, 5), sequences(stateTrack));
        assertEquals(
                List.of(new Presence(20L, java.util.OptionalLong.of(30L)),
                        new Presence(40L, java.util.OptionalLong.empty())),
                ((SubjectStateTrack) stateTrack.spec()).presence());
    }

    @Test
    void aSubjectOfTheFirstBarrierIsPartOfTheRecordingFromItsStart(@TempDir Path workspace) throws Exception {
        CaptureSubject alex = new CaptureSubject(
                TrackSubject.player(java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a")), "Alex");
        java.util.UUID observation = java.util.UUID.randomUUID();
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(presence(60L, 0, alex, false, observation));
        queue.closeForEnqueue();
        RawPacketFrame held = new RawPacketFrame(0L, 0L, 0, PacketPhase.PLAY, 2, PacketPayload.copyOf(new byte[] {3}));
        TrackKey alexKey = TrackKey.subject(alex.subject());
        BarrierCheckpointResult capture = new BarrierCheckpointResult(
                CheckpointCaptures.ORIGIN, CheckpointCaptures.ORIGIN,
                java.util.Map.of(alexKey, new BarrierCheckpointResult.Subject(alexKey, alex, List.of(held))));
        CheckpointScheduler scheduler = CheckpointCaptures.scheduler(
                Duration.ofHours(1), CheckpointCaptures.encoder(capture));
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace, "test-adapter", 0L, queue, ReplayBudget.builder().maxSegmentBytes(1024).build(), scheduler,
                reason -> { }, (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                }, artifacts -> { }, TestWorldDimensions.ANY, start -> { });
        appender.runWriterLoop();

        TrackWriter.TrackArtifacts stateTrack = appender.finishForFinalization().tracks().stream()
                .filter(track -> track.spec() instanceof SubjectStateTrack)
                .findFirst()
                .orElseThrow();

        assertEquals(List.of(new Presence(0L, java.util.OptionalLong.of(60L))),
                ((SubjectStateTrack) stateTrack.spec()).presence());
    }

    @Test
    void keepsBlockStateInTheBlockStateTrackOfItsWorld(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, Optional.of(OVERWORLD), false));
        CaptureContext chest = new CaptureContext(
                Optional.empty(), Optional.of(Key.key(OVERWORLD)), Optional.empty())
                .asBlockState();
        queue.enqueue(new CaptureBridge.CapturePacket(20L, 1L, 1, PacketPhase.PLAY, 6, PacketPayload.copyOf(new byte[] {9}), chest));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue, new ReplayCheckpoint(0, 0L, List.of()));
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        TrackWriter.TrackArtifacts blockTrack = tracks.stream()
                .filter(track -> track.spec() instanceof BlockStateTrack)
                .findFirst()
                .orElseThrow();
        assertEquals(OVERWORLD, ((BlockStateTrack) blockTrack.spec()).world());
        assertEquals(List.of(1), sequences(blockTrack));
        assertEquals(List.of(0), sequences(tracks.stream()
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow()));
        assertEquals(new SeekPoint(0L, 0, 0, 0L, false), blockTrack.index().points().getFirst());
    }

    @Test
    void waitsForTheWatchBeforeWritingTheFirstCheckpoint(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.closeForEnqueue();
        CompletableFuture<Void> watchReady = new CompletableFuture<>();
        CountDownLatch firstCapture = new CountDownLatch(1);
        CheckpointEncoder encoder = request -> {
            firstCapture.countDown();
            return CompletableFuture.completedFuture(CheckpointCaptures.first());
        };
        CheckpointScheduler scheduler = CheckpointCaptures.scheduler(Duration.ofHours(1), encoder);
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace, "test-adapter", 0L, queue,
                ReplayBudget.builder().maxSegmentBytes(1024).build(), scheduler,
                reason -> { }, (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                }, artifacts -> { }, TestWorldDimensions.ANY, start -> { },
                watchReady, Optional.empty());
        Thread writer = Thread.startVirtualThread(appender::runWriterLoop);

        assertTrue(!firstCapture.await(100, TimeUnit.MILLISECONDS),
                "the first checkpoint started before the watch was ready");
        watchReady.complete(null);
        assertTrue(firstCapture.await(5, TimeUnit.SECONDS));
        writer.join(5_000L);
        assertTrue(!writer.isAlive());
        assertTrue(appender.finishForFinalization().tracks().size() == 1);
    }

    private static List<Integer> sequences(TrackWriter.TrackArtifacts track) throws Exception {
        List<Integer> sequences = new ArrayList<>();
        for (Path segment : track.segmentFiles()) {
            for (RawPacketFrame frame : new ReplaySegmentReader().read(segment, track.spec()).frames()) {
                assertEquals(track.spec().frameWorld(), frame.world());
                sequences.add(frame.sequence());
            }
        }
        return sequences;
    }

    private static List<Integer> checkpointSequences(TrackWriter.TrackArtifacts track) throws Exception {
        return new ReplayCheckpointReader()
                .read(track.checkpointFiles().get(0), track.spec())
                .initializationFrames().stream()
                .map(RawPacketFrame::sequence)
                .toList();
    }

    private static CaptureBridge.CapturePacket presence(
            long time, int sequence, CaptureSubject subject, boolean present, java.util.UUID observation) {
        return new CaptureBridge.CapturePacket(time, 1L, sequence, PacketPhase.PLAY, 0,
                PacketPayload.copyOf(new byte[0]), CaptureContext.presence(subject, present, observation));
    }

    private static CaptureBridge.CapturePacket state(
            long time, int sequence, CaptureSubject subject, java.util.UUID observation) {
        return new CaptureBridge.CapturePacket(time, 1L, sequence, PacketPhase.PLAY, 2,
                PacketPayload.copyOf(new byte[] {9}),
                new CaptureContext(Optional.empty(), Optional.empty(), Optional.empty())
                        .observedBy(observation).withSubject(subject));
    }

    private static CaptureBridge.CapturePacket packet(
            long time, int sequence, Optional<String> world, boolean worldWide) {
        CaptureContext context = new CaptureContext(
                Optional.empty(), world.map(Key::key), Optional.empty());
        if (worldWide) {
            context = context.asGlobalScene();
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
        CheckpointScheduler scheduler = CheckpointCaptures.scheduler(
                Duration.ofHours(1),
                CheckpointCaptures.encoder(CheckpointCaptures.at(
                        recordingStart, 0L, initial.initializationFrames())));
        return new RecordingSegmentAppender(
                workspace,
                "test-adapter",
                recordingStart,
                queue,
                ReplayBudget.builder().maxSegmentBytes(maxSegmentBytes).build(),
                scheduler,
                reason -> {
                },
                (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                },
                artifacts -> {
                },
                TestWorldDimensions.ANY,
                start -> {
                });
    }
}
