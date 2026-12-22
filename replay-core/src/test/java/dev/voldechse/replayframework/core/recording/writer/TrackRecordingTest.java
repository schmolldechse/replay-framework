package dev.voldechse.replayframework.core.recording.writer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.NoteTrack;
import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.capture.SubjectPresence;
import dev.voldechse.replayframework.adapter.capture.TestEvents;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult.Contribution;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.recording.track.TestWorldDimensions;
import dev.voldechse.replayframework.core.recording.track.TrackWriter;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.subject.Presence;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TrackRecordingTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";

    @Test
    void routesFramesToTheTrackOfTheirWorld(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, new TrackTarget.World(OVERWORLD)));
        queue.enqueue(packet(20L, 1, new TrackTarget.World(NETHER)));
        queue.enqueue(packet(30L, 2, new TrackTarget.Global()));
        queue.enqueue(packet(40L, 3, new TrackTarget.World(OVERWORLD)));
        queue.closeForEnqueue();
        Contribution[] initial = {
                Contribution.whole(new TrackTarget.World(OVERWORLD), List.of(
                        RawPacketFrame.untimed(9, PacketPayload.copyOf(new byte[] {1})))),
                Contribution.whole(new TrackTarget.Global(), List.of(
                        RawPacketFrame.untimed(8, PacketPayload.copyOf(new byte[] {2}))))};

        RecordingSegmentAppender appender = appender(workspace, queue, initial);
        appender.runWriterLoop();
        RecordingSegmentAppender.RecordingArtifacts artifacts = appender.finishForFinalization();

        List<TrackWriter.TrackArtifacts> tracks = artifacts.tracks();
        assertEquals(List.of(GlobalTrack.TYPE, WorldTrack.TYPE, WorldTrack.TYPE),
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
        queue.enqueue(packet(20L, 0, new TrackTarget.World(NETHER)));
        queue.closeForEnqueue();
        Contribution[] initial = {
                Contribution.whole(new TrackTarget.World(OVERWORLD), List.of(
                        RawPacketFrame.untimed(9, PacketPayload.copyOf(new byte[] {1})))),
                Contribution.whole(new TrackTarget.Global(), List.of(
                        RawPacketFrame.untimed(8, PacketPayload.copyOf(new byte[] {2}))))};

        RecordingSegmentAppender appender = appender(workspace, queue, initial);
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        assertEquals(List.of(8), checkpointPackets(tracks.get(0)));
        assertEquals(List.of(9), checkpointPackets(tracks.get(1)));
        // The nether track has nothing at the first barrier: an anchor, but no file.
        assertEquals(List.of(), List.copyOf(tracks.get(2).checkpointFiles().keySet()));
        for (TrackWriter.TrackArtifacts track : tracks) {
            assertEquals(1, track.index().points().size());
            assertEquals(track.checkpointFiles().containsKey(0), track.index().points().getFirst().checkpointStored());
            for (Path file : track.checkpointFiles().values()) {
                assertTrue(file.startsWith(workspace.toRealPath().resolve(track.spec().directory())));
            }
        }
    }

    /** A type added later needs no code of the recording: its target says what its track is. */
    @Test
    void recordsATrackOfATypeTheFrameworkDoesNotKnow(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(20L, 0, new TrackTarget.World(OVERWORLD)));
        queue.enqueue(packet(30L, 1, new NoteTrack.Target("Trainer")));
        queue.enqueue(packet(40L, 2, new NoteTrack.Target("Trainer")));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue);
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        TrackWriter.TrackArtifacts notes = tracks.get(2);
        assertEquals(new NoteTrack(new TrackId(2), "Trainer"), notes.spec());
        assertEquals(List.of(1, 2), sequences(notes));
        assertEquals(1, notes.index().points().size(), "it shares the barriers of every track");
    }

    @Test
    void writesNoCheckpointFileForABarrierWithoutContent(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, new TrackTarget.World(OVERWORLD)));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue);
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
            queue.enqueue(packet(10L + sequence, sequence, new TrackTarget.World(OVERWORLD)));
        }
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue, 0L, 256);
        appender.runWriterLoop();
        TrackWriter.TrackArtifacts world = appender.finishForFinalization().tracks().stream()
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow();

        assertTrue(world.segmentFiles().size() > 3, "the segment limit rotates the track");
        assertEquals(1, world.index().points().size(), "one anchor for the one barrier, none per frame");
        assertEquals(world.segmentFiles().size(), world.index().segments().size());
        for (int ordinal = 0; ordinal < world.segmentFiles().size(); ordinal++) {
            var decoded = new ReplaySegmentReader().read(world.segmentFiles().get(ordinal));
            var window = world.index().segments().get(ordinal);
            assertEquals(decoded.header().startElapsedNanos(), window.startNanos());
            assertEquals(decoded.header().endElapsedNanos(), window.endNanos());
            assertEquals(decoded.header().frameCount(), window.frameCount());
        }
    }

    @Test
    void leavesOutAPacketCapturedBeforeTheRecordingStarted(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(900L, 0, new TrackTarget.World(OVERWORLD)));
        queue.enqueue(packet(1_100L, 1, new TrackTarget.World(OVERWORLD)));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue, 1_000L, 1024);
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
        queue.enqueue(packet(10L, 0, new TrackTarget.World(OVERWORLD)));
        TrackTarget state = new TrackTarget.Subject(new CaptureSubject(alex, "Alex"));
        queue.enqueue(TestEvents.packet(20L, 1L, 1, state, 2, new byte[] {9}));
        queue.enqueue(TestEvents.packet(30L, 1L, 2, state, 2, new byte[] {8}));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue);
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        TrackWriter.TrackArtifacts stateTrack = tracks.stream()
                .filter(track -> track.spec() instanceof SubjectTrack)
                .findFirst()
                .orElseThrow();
        SubjectTrack stateSpec = (SubjectTrack) stateTrack.spec();
        assertEquals(alex, stateSpec.subject().identity());
        assertEquals("Alex", stateSpec.subject().name());
        assertEquals(List.of(1, 2), sequences(stateTrack));
        assertEquals(List.of(0), sequences(tracks.stream()
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow()));
        assertEquals(new SeekPoint(0, 0L, false), stateTrack.index().points().getFirst());
    }

    @Test
    void notesWhenASubjectEnteredTheRecordingAndLeftIt(@TempDir Path workspace) throws Exception {
        CaptureSubject alex = new CaptureSubject(
                TrackSubject.player(java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a")), "Alex");
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(presence(20L, 0, alex, true));
        queue.enqueue(state(25L, 1, alex));
        queue.enqueue(presence(30L, 2, alex, false));
        queue.enqueue(presence(30L, 3, alex, false));
        queue.enqueue(presence(40L, 4, alex, true));
        queue.enqueue(state(45L, 5, alex));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue);
        appender.runWriterLoop();
        TrackWriter.TrackArtifacts stateTrack = appender.finishForFinalization().tracks().stream()
                .filter(track -> track.spec() instanceof SubjectTrack)
                .findFirst()
                .orElseThrow();

        // The events are no frames; the second leave changes nothing; the last stretch is open.
        assertEquals(List.of(1, 5), sequences(stateTrack));
        assertEquals(
                List.of(new Presence(20L, java.util.OptionalLong.of(30L)),
                        new Presence(40L, java.util.OptionalLong.empty())),
                ((SubjectTrack) stateTrack.spec()).presence());
    }

    @Test
    void aSubjectOfTheFirstBarrierIsPartOfTheRecordingFromItsStart(@TempDir Path workspace) throws Exception {
        CaptureSubject alex = new CaptureSubject(
                TrackSubject.player(java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a")), "Alex");
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(presence(60L, 0, alex, false));
        queue.closeForEnqueue();
        RawPacketFrame held = RawPacketFrame.untimed(2, PacketPayload.copyOf(new byte[] {3}));
        BarrierCheckpointResult capture = CheckpointCaptures.of(
                0L, 0L, Contribution.whole(new TrackTarget.Subject(alex), List.of(held)));
        CheckpointScheduler scheduler = CheckpointCaptures.scheduler(
                Duration.ofHours(1), CheckpointCaptures.encoder(capture));
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace, "test-adapter", 0L, queue, ReplayBudget.builder().maxSegmentBytes(1024).build(), scheduler,
                reason -> { }, (code, cause) -> {
                    throw new AssertionError("unexpected writer failure: " + code, cause);
                }, artifacts -> { }, TestWorldDimensions.ANY, start -> { });
        appender.runWriterLoop();

        TrackWriter.TrackArtifacts stateTrack = appender.finishForFinalization().tracks().stream()
                .filter(track -> track.spec() instanceof SubjectTrack)
                .findFirst()
                .orElseThrow();

        assertEquals(List.of(new Presence(0L, java.util.OptionalLong.of(60L))),
                ((SubjectTrack) stateTrack.spec()).presence());
    }

    @Test
    void keepsBlockStateInTheBlockStateTrackOfItsWorld(@TempDir Path workspace) throws Exception {
        SessionPacketQueue queue = new SessionPacketQueue(1024);
        queue.enqueue(packet(10L, 0, new TrackTarget.World(OVERWORLD)));
        TrackTarget chest = new TrackTarget.Container(OVERWORLD);
        queue.enqueue(TestEvents.packet(20L, 1L, 1, chest, 6, new byte[] {9}));
        queue.closeForEnqueue();

        RecordingSegmentAppender appender = appender(workspace, queue);
        appender.runWriterLoop();
        List<TrackWriter.TrackArtifacts> tracks = appender.finishForFinalization().tracks();

        TrackWriter.TrackArtifacts blockTrack = tracks.stream()
                .filter(track -> track.spec() instanceof ContainerTrack)
                .findFirst()
                .orElseThrow();
        assertEquals(OVERWORLD, ((ContainerTrack) blockTrack.spec()).world());
        assertEquals(List.of(1), sequences(blockTrack));
        assertEquals(List.of(0), sequences(tracks.stream()
                .filter(track -> track.spec() instanceof WorldTrack)
                .findFirst()
                .orElseThrow()));
        assertEquals(new SeekPoint(0, 0L, false), blockTrack.index().points().getFirst());
    }

    private static List<Integer> sequences(TrackWriter.TrackArtifacts track) throws Exception {
        List<Integer> sequences = new ArrayList<>();
        for (Path segment : track.segmentFiles()) {
            for (RawPacketFrame frame : new ReplaySegmentReader().read(segment).frames()) {
                sequences.add(frame.sequence());
            }
        }
        return sequences;
    }

    private static List<Integer> checkpointPackets(TrackWriter.TrackArtifacts track) throws Exception {
        return new ReplayCheckpointReader()
                .read(track.checkpointFiles().get(0))
                .frames().stream()
                .map(RawPacketFrame::packetId)
                .toList();
    }

    private static SubjectPresence presence(long time, int sequence, CaptureSubject subject, boolean present) {
        return TestEvents.presence(time, 1L, sequence, subject, present);
    }

    private static CapturedPacket state(long time, int sequence, CaptureSubject subject) {
        return TestEvents.packet(time, 1L, sequence, new TrackTarget.Subject(subject), 2, new byte[] {9});
    }

    private static CapturedPacket packet(long time, int sequence, TrackTarget target) {
        return TestEvents.packet(time, 1L, sequence, target, 1, new byte[] {7});
    }

    private static RecordingSegmentAppender appender(
            Path workspace, SessionPacketQueue queue, Contribution... first) {
        return appender(workspace, queue, 0L, 1024, first);
    }

    /** @param first what the first checkpoint of the recording holds */
    private static RecordingSegmentAppender appender(
            Path workspace, SessionPacketQueue queue, long recordingStart, long maxSegmentBytes,
            Contribution... first) {
        CheckpointScheduler scheduler = CheckpointCaptures.scheduler(
                Duration.ofHours(1),
                CheckpointCaptures.encoder(CheckpointCaptures.of(recordingStart, 0L, first)));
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
