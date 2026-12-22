package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.format.track.type.WorldDimension;
import java.util.Optional;

/** The dimensions of the worlds in recording tests: every world is an overworld. */
final class TestWorldDimensions {

    static final WorldDimension OVERWORLD = new WorldDimension("minecraft:overworld", -64, 384);

    static final WorldDimensions ANY = world -> Optional.of(OVERWORLD);

    private TestWorldDimensions() {
    }
}
