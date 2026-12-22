package dev.voldechse.replayframework.core.recording.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult.Contribution;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a barrier costs on disk: one anchor per track, a file only for a
 * track that had content. The files of a recording grow with its content,
 * not with tracks times barriers.
 */
class TrackSetBarrierCostTest {

    private static final int TRACKS = 200;
    private static final int BUSY = 10;
    private static final int BARRIERS = 120;

    @Test
    void filesFollowContentNotTracksTimesBarriers(@TempDir Path workspace) throws Exception {
        TrackSet tracks = new TrackSet(
                workspace, "test-adapter", ReplayBudget.builder().maxSegmentBytes(1 << 20).build(),
                world -> java.util.Optional.of(TestWorldDimensions.OVERWORLD));
        List<CaptureSubject> subjects = new ArrayList<>();
        for (int index = 0; index < TRACKS; index++) {
            subjects.add(new CaptureSubject(
                    TrackSubject.entity(new UUID(0L, index)), "entity-" + index, java.util.Optional.of("minecraft:cow")));
        }

        for (int index = 0; index < TRACKS; index++) {
            tracks.track(new TrackTarget.Subject(subjects.get(index)));
        }

        for (int ordinal = 0; ordinal < BARRIERS; ordinal++) {
            List<Contribution> contributions = new ArrayList<>();
            for (int index = 0; index < TRACKS; index++) {
                // Only a few subjects have state at a barrier; the rest are alive but unchanged.
                List<RawPacketFrame> frames = index < BUSY
                        ? List.of(RawPacketFrame.untimed(1, PacketPayload.copyOf(new byte[8])))
                        : List.of();
                contributions.add(Contribution.whole(new TrackTarget.Subject(subjects.get(index)), frames));
            }
            tracks.writeBarrier(
                    new BarrierTimeline.Barrier(ordinal, ordinal * 1_000L), contributions, List.of());
        }
        tracks.finishAll();

        List<TrackWriter.TrackArtifacts> artifacts = tracks.artifacts();
        assertEquals(TRACKS, artifacts.size());
        long files = 0;
        for (TrackWriter.TrackArtifacts track : artifacts) {
            assertEquals(BARRIERS, track.index().points().size(), "every track has an anchor at every barrier");
            files += track.checkpointFiles().size();
        }
        assertEquals((long) BUSY * BARRIERS, files);
        try (Stream<Path> all = Files.walk(workspace)) {
            assertEquals(files, all.filter(path -> path.toString().endsWith(".checkpoint")).count());
        }
        assertTrue(files < (long) TRACKS * BARRIERS / 10, "a fraction of tracks times barriers");
    }
}
