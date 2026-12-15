package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.recording.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.format.track.WorldDimension;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A world track records the dimension the server reports for its world. */
class TrackSetDimensionTest {

    private static final WorldDimension NETHER = new WorldDimension("minecraft:the_nether", 0, 256);

    @Test
    void theTrackOfAWorldCarriesTheDimensionOfThatWorld(@TempDir Path workspace) throws Exception {
        TrackSet tracks = new TrackSet(workspace, "test-adapter", ReplayBudget.builder().maxSegmentBytes(1024).build(),
                world -> world.equals("minecraft:the_nether")
                        ? Optional.of(NETHER)
                        : Optional.of(TestWorldDimensions.OVERWORLD));

        TrackWriter nether = tracks.track(TrackKeys.scene(Optional.of("minecraft:the_nether")));
        TrackWriter overworld = tracks.track(TrackKeys.scene(Optional.of("minecraft:overworld")));

        assertEquals(Optional.of(NETHER), nether.descriptor().dimension());
        assertEquals(Optional.of(TestWorldDimensions.OVERWORLD), overworld.descriptor().dimension());
    }

    @Test
    void aWorldTheServerKnowsNoDimensionForFailsTheRecording(@TempDir Path workspace) {
        TrackSet tracks = new TrackSet(workspace, "test-adapter", ReplayBudget.builder().maxSegmentBytes(1024).build(),
                world -> Optional.empty());

        assertThrows(CorruptWriterException.class,
                () -> tracks.track(TrackKeys.scene(Optional.of("minecraft:the_nether"))));
    }
}
