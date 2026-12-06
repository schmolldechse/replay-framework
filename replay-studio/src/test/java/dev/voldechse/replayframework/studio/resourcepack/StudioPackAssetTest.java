package dev.voldechse.replayframework.studio.resourcepack;

import java.util.Arrays;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioPackAssetTest {

    @Test
    void definesStableItemKeysAndUiGlyphsWithoutGaps() {
        assertEquals(15, StudioPackAsset.values().length);
        assertEquals(
                IntStream.rangeClosed(0xE100, 0xE10E).boxed().toList(),
                Arrays.stream(StudioPackAsset.values())
                        .mapToInt(StudioPackAsset::glyphCodePoint)
                        .boxed()
                        .toList());

        assertEquals(
                "replay_example:speed_0_25",
                StudioPackAsset.SPEED_0_25.itemModelKey().orElseThrow());
        assertEquals(
                "assets/replay_example/textures/item/speed_0_25.png",
                StudioPackAsset.SPEED_0_25.itemTexturePath().orElseThrow());
        assertFalse(StudioPackAsset.BUFFER_INDICATOR.itemModelKey().isPresent());
        assertFalse(StudioPackAsset.BUFFER_INDICATOR.itemTexturePath().isPresent());
    }

    @Test
    void exposesEachGlyphAsExactlyOneCodePoint() {
        for (StudioPackAsset asset : StudioPackAsset.values()) {
            assertEquals(1, asset.glyphText().codePointCount(0, asset.glyphText().length()));
            assertTrue(asset.glyphText().codePointAt(0) == asset.glyphCodePoint());
        }
    }
}
