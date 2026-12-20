package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.BlockStateDecoder;
import dev.voldechse.replayframework.adapter.playback.SubjectStateDecoder;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.track.Presence;
import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class StateTracksTest {

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    /** Barriers at 0 and 10 seconds. */
    private static final ReplayIndex REFERENCE = ReplayIndex.of(List.of(
            new SeekPoint(0L, 0, 0, 0L, true), new SeekPoint(10_000_000_000L, 1, 0, 0L, true)),
            List.of(new dev.voldechse.replayframework.format.index.SegmentWindow(0L, 12_000_000_000L, 2L)));

    private final AtomicInteger opened = new AtomicInteger();
    private final AtomicInteger checkpointReads = new AtomicInteger();
    private final AtomicInteger decodes = new AtomicInteger();

    @Test
    void readsTheCheckpointOfTheBarrierAndTheFramesUpToThePosition() {
        FakeTrack track = new FakeTrack(
                Map.of(0, List.of(frame(0L)), 1, List.of(frame(10_000_000_000L), frame(10_000_000_000L))),
                List.of(frame(2_000_000_000L), frame(11_000_000_000L), frame(12_000_000_000L)));
        SubjectStateTracks states = states(track);

        assertEquals(Optional.of(2), frameCount(states, Duration.ofSeconds(5)));
        assertEquals(Optional.of(3), frameCount(states, Duration.ofMillis(11_500)));
        assertEquals(1, opened.get());
    }

    @Test
    void repeatedQueriesReuseTheCheckpointAndTheDecodedState() {
        FakeTrack track = new FakeTrack(
                Map.of(0, List.of(frame(0L)), 1, List.of(frame(10_000_000_000L))),
                List.of(frame(2_000_000_000L), frame(3_000_000_000L)));
        SubjectStateTracks states = states(track);

        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_500)));
        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_600)));
        assertEquals(Optional.of(3), frameCount(states, Duration.ofMillis(3_500)));
        assertEquals(1, checkpointReads.get());
        assertEquals(2, decodes.get());

        assertEquals(Optional.of(1), frameCount(states, Duration.ofSeconds(11)));
        assertEquals(2, checkpointReads.get());
    }

    @Test
    void knowsNothingOfUnknownSubjectsOrOutsideTheScope() {
        SubjectStateTracks states = states(new FakeTrack(Map.of(0, List.of(), 1, List.of()), List.of()), List.of());

        assertEquals(Optional.empty(), frameCount(states, Duration.ofSeconds(5)));
        assertEquals(Optional.empty(), states.state(RecordedSubject.entity(ALEX), Duration.ofSeconds(5))
                .toCompletableFuture().join());
    }

    @Test
    void aSubjectHasNoStateWhereTheRecordingDidNotKeepIt() {
        FakeTrack track = new FakeTrack(
                Map.of(0, List.of(frame(0L)), 1, List.of(frame(10_000_000_000L))),
                List.of(frame(2_000_000_000L), frame(3_000_000_000L)));
        SubjectStateTracks states = states(track, List.of(new Presence(
                0L, java.util.OptionalLong.of(2_500_000_000L))));

        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_400)));
        // It left at 2.5 s: the frame at 3 s is no longer its own, and neither is anything after.
        assertEquals(Optional.empty(), frameCount(states, Duration.ofMillis(2_500)));
        assertEquals(Optional.empty(), frameCount(states, Duration.ofSeconds(11)));
    }

    @Test
    void aSubjectThatReturnedHasOnlyTheStateSinceItCameBack() {
        // Barrier 0 at 0 s holds a state from the first stretch; the second stretch begins at 4 s.
        FakeTrack track = new FakeTrack(
                Map.of(0, List.of(frame(0L)), 1, List.of()),
                List.of(frame(2_000_000_000L), frame(4_000_000_000L), frame(5_000_000_000L)));
        SubjectStateTracks states = states(track, List.of(
                new Presence(0L, java.util.OptionalLong.of(3_000_000_000L)),
                new Presence(4_000_000_000L, java.util.OptionalLong.empty())));

        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(2_500)));
        assertEquals(Optional.empty(), frameCount(states, Duration.ofMillis(3_500)));
        // Neither the barrier's checkpoint nor the frame at 2 s belongs to the second stretch.
        assertEquals(Optional.of(2), frameCount(states, Duration.ofMillis(5_500)));
    }

    @Test
    void readsABlockFromTheBlockStateTrackOfItsWorldOncePerPositionAndFrames() {
        FakeTrack track = new FakeTrack(
                Map.of(0, List.of(frame(0L)), 1, List.of(frame(10_000_000_000L))),
                List.of(frame(2_000_000_000L)));
        SubjectStateTracks states = states(track);
        BlockStateTracks blocks = blocks(track);
        var chest = new dev.voldechse.replayframework.api.recording.BlockPosition(1, 64, 1);
        var barrel = new dev.voldechse.replayframework.api.recording.BlockPosition(2, 64, 1);

        assertEquals(Optional.of(2), blockFrameCount(blocks, "minecraft:overworld", chest));
        assertEquals(Optional.of(2), blockFrameCount(blocks, "minecraft:overworld", chest));
        assertEquals(Optional.of(2), blockFrameCount(blocks, "minecraft:overworld", barrel));
        assertEquals(Optional.empty(), blockFrameCount(blocks, "minecraft:the_nether", chest));

        assertEquals(2, decodes.get());
        assertEquals(1, checkpointReads.get());
    }

    private static Optional<Integer> blockFrameCount(
            BlockStateTracks states, String world, dev.voldechse.replayframework.api.recording.BlockPosition block) {
        return states.block(world, block, Duration.ofMillis(2_500)).toCompletableFuture().join()
                .map(state -> state.aspect(SubjectState.EXPERIENCE).orElseThrow().level());
    }

    private Optional<Integer> frameCount(SubjectStateTracks states, Duration position) {
        return states.state(RecordedSubject.player(ALEX), position).toCompletableFuture().join()
                .map(state -> state.aspect(SubjectState.EXPERIENCE).orElseThrow().level());
    }

    private SubjectStateTracks states(FakeTrack track) {
        return states(track, List.of(new Presence(0L, java.util.OptionalLong.empty())));
    }

    private SubjectStateTracks states(FakeTrack track, List<Presence> presence) {
        SubjectStateTrack subject = TrackSpec.subjectState(
                new TrackId(2), SubjectSpec.player(TrackSubject.player(ALEX), "Alex"), presence);
        return new SubjectStateTracks(
                List.of(
                        TrackSpec.global(new TrackId(0)),
                        subject,
                        TrackSpec.blockState(new TrackId(3), "minecraft:overworld")),
                REFERENCE,
                20_000_000_000L,
                new CountingBridge(),
                opening -> {
                    opened.incrementAndGet();
                    return CompletableFuture.completedFuture(new MergedTrackData.Track(track, Map.of(
                            0, new SeekPoint(0L, 0, 0, 0L, true),
                            1, new SeekPoint(10_000_000_000L, 1, 0, 0L, true))));
                });
    }

    private BlockStateTracks blocks(FakeTrack track) {
        return new BlockStateTracks(
                List.of(
                        TrackSpec.global(new TrackId(0)),
                        TrackSpec.subjectState(new TrackId(2), SubjectSpec.player(TrackSubject.player(ALEX), "Alex"), List.of()),
                        TrackSpec.blockState(new TrackId(3), "minecraft:overworld")),
                REFERENCE,
                20_000_000_000L,
                new CountingBridge(),
                opening -> {
                    opened.incrementAndGet();
                    return CompletableFuture.completedFuture(new MergedTrackData.Track(track, Map.of(
                            0, new SeekPoint(0L, 0, 0, 0L, true),
                            1, new SeekPoint(10_000_000_000L, 1, 0, 0L, true))));
                });
    }

    private static RawPacketFrame frame(long elapsedNanos) {
        return new RawPacketFrame(elapsedNanos, 0L, 0, PacketPhase.PLAY, 1, PacketPayload.copyOf(new byte[0]));
    }

    /** Reports the number of frames it was given as the experience level. */
    private final class CountingBridge implements SubjectStateDecoder, BlockStateDecoder {
        @Override
        public Optional<SubjectState> decodeBlock(
                dev.voldechse.replayframework.api.recording.BlockPosition position, List<RawPacketFrame> frames) {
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

    private final class FakeTrack implements PlaybackTimeline.PlaybackData {
        @Override
        public void close() {
        }

        private final Map<Integer, List<RawPacketFrame>> checkpoints;
        private final List<RawPacketFrame> frames;

        private FakeTrack(Map<Integer, List<RawPacketFrame>> checkpoints, List<RawPacketFrame> frames) {
            this.checkpoints = checkpoints;
            this.frames = frames;
        }

        @Override
        public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position, PlaybackSpeed speed, PrefetchPlanner.Direction direction) {
            return CompletableFuture.completedFuture(
                    new PlaybackTimeline.BufferProgress(Duration.ZERO, Duration.ZERO, true));
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> checkpointFrames(SeekPoint point) {
            checkpointReads.incrementAndGet();
            return CompletableFuture.completedFuture(checkpoints.get(point.checkpointOrdinal()));
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesBetween(Duration start, Duration end) {
            return CompletableFuture.completedFuture(List.of());
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesAfter(SeekPoint checkpoint, Duration endExclusive) {
            return CompletableFuture.completedFuture(frames.stream()
                    .filter(frame -> frame.elapsedNanos() > checkpoint.elapsedNanos())
                    .filter(frame -> frame.elapsedNanos() < endExclusive.toNanos())
                    .toList());
        }

        @Override
        public PlaybackTimeline.BufferProgress progress(Duration position) {
            return new PlaybackTimeline.BufferProgress(Duration.ZERO, Duration.ZERO, true);
        }
    }
}
