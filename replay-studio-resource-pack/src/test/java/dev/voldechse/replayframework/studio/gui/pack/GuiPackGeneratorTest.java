package dev.voldechse.replayframework.studio.gui.pack;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuiPackGeneratorTest {

    @TempDir
    Path folder;

    @Test
    void cutsLargeImagesIntoTilesAndListsThem() throws IOException {
        source(300, 270);

        GuiPackGenerator.generate(folder, folder.resolve("out"));

        Properties manifest = new Properties();
        try (InputStream input = Files.newInputStream(folder.resolve("out/layout/gui-layout.properties"))) {
            manifest.load(input);
        }
        assertEquals("test:gui", manifest.getProperty("font"));
        assertEquals("panel", manifest.getProperty("layout.main.panel"));
        // 300 wide: two tiles of 150 in a row; 270 high: two rows of 135
        assertEquals("300:270:135:|", manifest.getProperty("image.panel"));
        assertEquals("16:9:9:", manifest.getProperty("image.dot"));
        assertEquals("100:16:16:", manifest.getProperty("image.btn_plain_100"));
        String font = Files.readString(folder.resolve("out/pack/assets/test/font/gui.json"));
        assertTrue(font.contains("\\uE203"));
        assertTrue(Files.exists(folder.resolve("out/pack/assets/test/textures/font/panel_1_1.png")));
    }

    @Test
    void measuresImagesInUnitsWhenTheyAreDrawnSharper() throws IOException {
        Files.writeString(folder.resolve("layout.properties"), "namespace=test\nscale=4\nlayouts=main\n"
                + "main.panel=panel.png\nmain.regions=body:10:100:1:3\nmain.buttonWidth=100\n");
        image("panel.png", 400, 360);

        GuiPackGenerator.generate(folder, folder.resolve("out"));

        Properties manifest = new Properties();
        try (InputStream input = Files.newInputStream(folder.resolve("out/layout/gui-layout.properties"))) {
            manifest.load(input);
        }
        assertEquals("100:90:45:\uE200\uE120\uE201|\uE202\uE120\uE203", manifest.getProperty("image.panel"));
        assertTrue(Files.readString(folder.resolve("out/pack/assets/test/font/gui.json")).contains("\"height\": 45"));
    }

    @Test
    void rejectsATileThatIsFullyTransparentAtItsRightEdge() throws IOException {
        source(300, 90);
        BufferedImage hollow = new BufferedImage(300, 90, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(hollow, "png", folder.resolve("panel.png").toFile());

        assertThrows(IllegalArgumentException.class,
                () -> GuiPackGenerator.generate(folder, folder.resolve("out")));
    }

    private void source(int width, int height) throws IOException {
        Files.writeString(folder.resolve("layout.properties"), "namespace=test\nlayouts=main\n"
                + "main.panel=panel.png\nmain.regions=body:10:100:1:3\nmain.buttonWidth=100\n"
                + "sprites=dot\nbuttons=btn_plain_100\n");
        image("panel.png", width, height);
        image("dot.png", 16, 9);
        image("btn_plain_100.png", 100, 16);
    }

    private void image(String name, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, 0xFF18181B);
            }
        }
        ImageIO.write(image, "png", folder.resolve(name).toFile());
    }
}
