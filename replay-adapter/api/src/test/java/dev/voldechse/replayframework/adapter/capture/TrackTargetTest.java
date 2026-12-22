package dev.voldechse.replayframework.adapter.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** A target addresses a track and knows how to describe it. */
class TrackTargetTest {

    private static final String NETHER = "minecraft:the_nether";
    private static final WorldDimension DIMENSION = new WorldDimension(NETHER, 0, 256);
    private static final Function<String, WorldDimension> DIMENSIONS = world -> DIMENSION;
    private static final TrackSubject DONKEY = TrackSubject.entity(new UUID(0L, 7L));

    @Test
    void theTrackATargetDescribesHasTheTargetsKey() {
        TrackId id = new TrackId(3);
        for (TrackTarget target : List.of(
                new TrackTarget.Global(),
                new TrackTarget.World(NETHER),
                new TrackTarget.Subject(new CaptureSubject(TrackSubject.player(new UUID(0L, 1L)), "Alex")),
                new TrackTarget.Subject(new CaptureSubject(DONKEY, "", Optional.of("minecraft:donkey"))),
                new TrackTarget.Container(NETHER))) {
            assertEquals(target.key(), target.describe(id, DIMENSIONS).key());
            assertEquals(id, target.describe(id, DIMENSIONS).id());
        }
    }

    @Test
    void aWorldTrackGetsTheDimensionOfItsWorld() {
        WorldTrack track = (WorldTrack) new TrackTarget.World(NETHER).describe(new TrackId(1), DIMENSIONS);

        assertEquals(DIMENSION, track.dimension());
    }

    @Test
    void anEntityWithoutATypeHasNoTrack() {
        TrackTarget unknown = new TrackTarget.Subject(new CaptureSubject(DONKEY, ""));

        assertThrows(IllegalArgumentException.class, () -> unknown.describe(new TrackId(1), DIMENSIONS));
    }
}
