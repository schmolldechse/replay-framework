package dev.voldechse.replayframework.core.recording.track;

import dev.voldechse.replayframework.format.track.type.WorldDimension;
import java.util.Optional;

/** The dimensions of the worlds in recording tests: every world is an overworld. */
public final class TestWorldDimensions {

    static final WorldDimension OVERWORLD = new WorldDimension("minecraft:overworld", -64, 384);

    public static final WorldDimensions ANY = world -> Optional.of(OVERWORLD);

    private TestWorldDimensions() {
    }
}
