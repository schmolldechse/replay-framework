package dev.voldechse.replayframework.core.playback.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.adapter.playback.scene.BlockStateDecoder;
import dev.voldechse.replayframework.adapter.playback.scene.SubjectStateDecoder;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.core.playback.track.TestTrack;
import dev.voldechse.replayframework.core.playback.track.TrackReader;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.subject.Presence;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class StateTracksTest {

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final String OVERWORLD = "minecraft:overworld";
    private static final BlockPosition CHEST = new BlockPosition(1, 64, 1);
    private static final BlockPosition BARREL = new BlockPosition(2, 64, 1);
    private static final BarrierTimeline BARRIERS = BarrierTimeline.ofTimes(List.of(0L, seconds(10)));
    private static final List<Presence> ALWAYS = List.of(new Presence(0L, OptionalLong.empty()));

    private final AtomicInteger opened = new AtomicInteger();
    private final AtomicInteger decodes = new AtomicInteger();
    private TestTrack track;

    @Test
    void readsTheCheckpointOfTheBarrierAndTheFramesUpToThePosition() throws IOException {
        SubjectStates states = subjects(ALWAYS,
                Map.of(0, List.of(frame(0L)), 1, List.of(frame(0L), frame(0L))),
                List.of(frame(seconds(2)), frame(seconds(11)), frame(seconds(12))));

        assertEquals(Optional.of(2), frameCount(states, Duration.ofSeconds(5)));
        assertEquals(Optional.of(3), frameCount(states, Duration.ofMillis(11_500)));
        assertEquals(1, opened.get());
    }

    @Test
    void repeatedQuestionsReuseWhatWasReadAndDecoded() throws IOException {
        SubjectStates states = subjects(ALWAYS,
                Map.of(0, List.of(frame(0L)), 1, List.of(frame(0L))),
                List.of(frame(seconds(2)), frame(seconds(3))));

        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_500)));
        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_600)));
        assertEquals(Optional.of(3), frameCount(states, Duration.ofMillis(3_500)));
        assertEquals(1, track.checkpointReads.get());
        assertEquals(1, track.segmentReads.get());
        assertEquals(2, decodes.get());

        assertEquals(Optional.of(1), frameCount(states, Duration.ofSeconds(11)));
        assertEquals(2, track.checkpointReads.get());
    }

    @Test
    void knowsNothingOfUnknownSubjectsOrOutsideTheirPresence() throws IOException {
        SubjectStates states = subjects(List.of(), Map.of(), List.of());

        assertEquals(Optional.empty(), frameCount(states, Duration.ofSeconds(5)));
        assertEquals(Optional.empty(), states.state(RecordedSubject.entity(ALEX), Duration.ofSeconds(5)));
        assertEquals(0, opened.get(), "no track is opened for a state there cannot be");
    }

    @Test
    void aSubjectHasNoStateWhereTheRecordingDidNotKeepIt() throws IOException {
        SubjectStates states = subjects(
                List.of(new Presence(0L, OptionalLong.of(2_500_000_000L))),
                Map.of(0, List.of(frame(0L)), 1, List.of(frame(0L))),
                List.of(frame(seconds(2)), frame(seconds(3))));

        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_400)));
        // It left at 2.5 s: the frame at 3 s is no longer its own, and neither is anything after.
        assertEquals(Optional.empty(), frameCount(states, Duration.ofMillis(2_500)));
        assertEquals(Optional.empty(), frameCount(states, Duration.ofSeconds(11)));
    }

    @Test
    void aSubjectThatReturnedHasOnlyTheStateSinceItCameBack() throws IOException {
        // Barrier 0 at 0 s holds a state from the first stretch; the second stretch begins at 4 s.
        SubjectStates states = subjects(
                List.of(new Presence(0L, OptionalLong.of(seconds(3))), new Presence(seconds(4), OptionalLong.empty())),
                Map.of(0, List.of(frame(0L))),
                List.of(frame(seconds(2)), frame(seconds(4)), frame(seconds(5))));

        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_500)));
        assertEquals(Optional.empty(), frameCount(states, Duration.ofMillis(3_500)));
        // Neither the barrier's checkpoint nor the frame at 2 s belongs to the second stretch.
        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(5_500)));
    }

    @Test
    void readsAContainerFromTheTrackOfItsWorldOncePerPosition() throws IOException {
        ContainerTrack containers = new ContainerTrack(new TrackId(3), OVERWORLD);
        track = TestTrack.of(containers, BARRIERS, Map.of(0, List.of(frame(0L))), List.of(frame(seconds(2))));
        ContainerStates states = new ContainerStates(manifest(containers), new CountingDecoder(), this::open);

        assertEquals(Optional.of(2), blockFrameCount(states, OVERWORLD, CHEST));
        assertEquals(Optional.of(2), blockFrameCount(states, OVERWORLD, CHEST));
        assertEquals(Optional.of(2), blockFrameCount(states, OVERWORLD, BARREL));
        assertEquals(Optional.empty(), blockFrameCount(states, "minecraft:the_nether", CHEST));

        assertEquals(2, decodes.get());
        assertEquals(1, track.checkpointReads.get());
    }

    @Test
    void aTrackThatCouldNotBeOpenedIsTriedAgain() throws IOException {
        SubjectTrack subject = new SubjectTrack(new TrackId(2), new SubjectSpec.Player(ALEX, "Alex"), ALWAYS);
        track = TestTrack.of(subject, BARRIERS, Map.of(0, List.of(frame(0L))), List.of());
        SubjectStates states = new SubjectStates(manifest(subject), new CountingDecoder(), asked -> {
            if (opened.incrementAndGet() == 1) {
                throw new IOException("storage is away");
            }
            return track;
        });

        assertThrows(IOException.class, () -> frameCount(states, Duration.ofSeconds(1)));
        assertEquals(Optional.of(1), frameCount(states, Duration.ofSeconds(1)));
    }

    @Test
    void aClosedPlaybackAnswersNothing() {
        SubjectStates states = subjects(ALWAYS, Map.of(), List.of());

        states.close();

        assertThrows(IllegalStateException.class, () -> frameCount(states, Duration.ofSeconds(1)));
    }

    private static Optional<Integer> blockFrameCount(ContainerStates states, String world, BlockPosition block)
            throws IOException {
        return states.contents(world, block, Duration.ofMillis(2_500)).map(StateTracksTest::level);
    }

    private static Optional<Integer> frameCount(SubjectStates states, Duration position) throws IOException {
        return states.state(RecordedSubject.player(ALEX), position).map(StateTracksTest::level);
    }

    private static int level(SubjectState state) {
        return state.aspect(SubjectState.EXPERIENCE).orElseThrow().level();
    }

    private SubjectStates subjects(
            List<Presence> presence, Map<Integer, List<RawPacketFrame>> checkpoints, List<RawPacketFrame> frames) {
        SubjectTrack subject = new SubjectTrack(new TrackId(2), new SubjectSpec.Player(ALEX, "Alex"), presence);
        track = TestTrack.of(subject, BARRIERS, checkpoints, frames);
        return new SubjectStates(manifest(subject), new CountingDecoder(), this::open);
    }

    private TrackReader open(TrackSpec asked) {
        opened.incrementAndGet();
        assertEquals(track.track(), asked);
        return track;
    }

    private static ReplayManifest manifest(TrackSpec track) {
        List<TrackSpec> tracks = List.of(new GlobalTrack(new TrackId(0)), track);
        return ReplayManifest.of(
                new UUID(0L, 1L).toString(), "paper-26.3", 777, "fingerprint", 1, seconds(20), BARRIERS, tracks,
                tracks.stream().map(spec -> new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, spec.directory() + "/index.bin", 1L, "0".repeat(64))).toList());
    }

    private static long seconds(int value) {
        return value * 1_000_000_000L;
    }

    private static RawPacketFrame frame(long elapsedNanos) {
        return new RawPacketFrame(elapsedNanos, 0L, 0, 1, PacketPayload.copyOf(new byte[0]));
    }

    /** Reports the number of frames it was given as the experience level. */
    private final class CountingDecoder implements SubjectStateDecoder, BlockStateDecoder {
        @Override
        public Optional<SubjectState> decodeBlock(BlockPosition position, List<RawPacketFrame> frames) {
            return decodeState(null, frames);
        }

        @Override
        public Optional<SubjectState> decodeState(RecordedSubject subject, List<RawPacketFrame> frames) {
            decodes.incrementAndGet();
            return Optional.of(SubjectState.builder()
                    .put(SubjectState.EXPERIENCE, new SubjectState.Experience(frames.size(), 0.0F, 0))
                    .build());
        }
    }
}
