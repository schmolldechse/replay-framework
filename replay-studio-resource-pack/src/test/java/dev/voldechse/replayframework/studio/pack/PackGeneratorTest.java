package dev.voldechse.replayframework.studio.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackGeneratorTest {

    @TempDir
    Path folder;

    @Test
    void cutsLargeImagesIntoTilesAndListsThem() throws IOException {
        manifest(1, 300, 270);
        image("panel_main", 300, 270);
        image("dot", 16, 9);
        image("btn_plain_100", 100, 16);

        Properties layout = generate();

        assertEquals("test:gui", layout.getProperty("font"));
        assertEquals("panel_main", layout.getProperty("layout.main.panel"));
        assertEquals("body:10:80:1:3", layout.getProperty("layout.main.regions"));
        // 300 wide: two tiles of 150 in a row; 270 high: two rows of 135
        assertEquals("300:270:135:|", layout.getProperty("image.panel_main"));
        assertEquals("16:9:9:", layout.getProperty("image.dot"));
        assertEquals("100:16:16:", layout.getProperty("image.btn_plain_100"));
        String font = Files.readString(folder.resolve("out/pack/assets/test/font/gui.json"));
        assertTrue(font.contains("\"ascent\": -128"), "the lower row hangs one tile lower");
        assertTrue(Files.exists(folder.resolve("out/pack/assets/test/textures/font/panel_main_1_1.png")));
    }

    @Test
    void measuresImagesInUnitsWhenTheyAreDrawnSharper() throws IOException {
        manifest(4, 100, 90);
        image("panel_main", 400, 360);
        image("dot", 64, 36);
        image("btn_plain_100", 400, 64);

        Properties layout = generate();

        assertEquals("100:90:45:|", layout.getProperty("image.panel_main"));
        assertTrue(Files.readString(folder.resolve("out/pack/assets/test/font/gui.json")).contains("\"height\": 45"));
    }

    @Test
    void rejectsATileThatIsFullyTransparentAtItsRightEdge() throws IOException {
        manifest(1, 300, 90);
        ImageIO.write(new BufferedImage(300, 90, BufferedImage.TYPE_INT_ARGB), "png",
                folder.resolve("panel_main.png").toFile());
        image("dot", 16, 9);
        image("btn_plain_100", 100, 16);

        assertThrows(IllegalArgumentException.class, this::generate);
    }

    @Test
    void rejectsAnImageWhoseSizeDiffersFromTheManifest() throws IOException {
        manifest(1, 300, 90);
        image("panel_main", 310, 90);
        image("dot", 16, 9);
        image("btn_plain_100", 100, 16);

        assertThrows(IllegalArgumentException.class, this::generate);
    }

    @Test
    void rejectsARegionOutsideItsPanel() throws IOException {
        manifest(1, 300, 18);
        assertThrows(IllegalArgumentException.class, this::generate);
    }

    @Test
    void liftsASpinnerFrameFromTheSubtitleToTheMiddleOfTheScreen() throws IOException {
        Files.writeString(folder.resolve("pack.json"), """
                {"namespace": "test", "scale": 1,
                 "images": [{"name": "turn", "kind": "spinner", "width": 18, "height": 21}],
                 "layouts": [], "typefaces": []}
                """);
        image("turn", 18, 21);

        generate();

        String font = Files.readString(folder.resolve("out/pack/assets/test/font/gui.json"));
        assertTrue(font.contains("\"ascent\": 21"), font);
        // A subtitle starts 5 units below the middle and its baseline 7 units below that, at twice the
        // size. The drawing fills the upper 18 units of the frame, so its middle is the screen's.
        assertEquals(0, 5 + Glyphs.TEXT_ASCENT - Glyphs.SPINNER_ASCENT + 18 / 2);
    }

    private Properties generate() throws IOException {
        PackGenerator.generate(folder.resolve("pack.json"), folder.resolve("out"));
        Properties layout = new Properties();
        try (InputStream input = Files.newInputStream(folder.resolve("out/layout/gui-layout.properties"))) {
            layout.load(input);
        }
        return layout;
    }

    private void manifest(int scale, int width, int height) throws IOException {
        Files.writeString(folder.resolve("pack.json"), """
                {"namespace": "test", "scale": %d,
                 "images": [{"name": "panel_main", "kind": "panel", "width": %d, "height": %d},
                            {"name": "dot", "kind": "sprite", "width": 16, "height": 9},
                            {"name": "btn_plain_100", "kind": "button", "width": 100, "height": 16}],
                 "layouts": [{"name": "main", "panel": "panel_main", "buttonWidth": 100, "columns": 1,
                              "regions": [{"name": "body", "x": 10, "width": 80, "line": 1, "lines": 3}]}],
                 "typefaces": []}
                """.formatted(scale, width, height));
    }

    private void image(String name, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, 0xFF18181B);
            }
        }
        ImageIO.write(image, "png", folder.resolve(name + ".png").toFile());
    }
}
