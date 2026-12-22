package dev.voldechse.replayframework.adapter.playback.scene;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ObserverAnchorTest {

    @Test
    void rejectsNonFiniteReplayCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> new ObserverAnchor(
                ObserverAnchor.Kind.PLAYER,
                "minecraft:overworld",
                Double.NaN,
                64.0D,
                0.0D,
                0.0F,
                0.0F));
    }
}
