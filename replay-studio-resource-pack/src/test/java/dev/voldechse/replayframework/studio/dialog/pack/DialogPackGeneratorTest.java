package dev.voldechse.replayframework.studio.dialog.pack;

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

class DialogPackGeneratorTest {

    @TempDir
    Path folder;

    @Test
    void aWidePanelIsSplitAndDescribed() throws IOException {
        source(304, 90, 190);

        DialogPackGenerator.generate(folder, folder.resolve("out"));

        Properties manifest = new Properties();
        try (InputStream input = Files.newInputStream(folder.resolve("out/layout/dialog-layout.properties"))) {
            manifest.load(input);
        }
        assertEquals("test:dialog", manifest.getProperty("font"));
        assertEquals("menu:5:90:57408,content:109:190:57409", manifest.getProperty("regions"));
        assertEquals("\uE000\uE120\uE001", manifest.getProperty("panel"));
        assertEquals("\uE004\uE120\uE005", manifest.getProperty("close"));
        String font = Files.readString(folder.resolve("out/pack/assets/test/font/dialog.json"));
        assertTrue(font.contains("\\uE000\\uE001"));
        assertTrue(Files.exists(folder.resolve("out/pack/assets/test/textures/font/fill7.png")));
    }

    @Test
    void aBarOfTheWrongSizeIsRefused() throws IOException {
        source(304, 90, 180);

        assertThrows(IllegalArgumentException.class,
                () -> DialogPackGenerator.generate(folder, folder.resolve("out")));
    }

    private void source(int panel, int menuBar, int rowBar) throws IOException {
        Files.writeString(folder.resolve("layout.properties"), "namespace=test\npadding=5\nregions=menu,content\n"
                + "menu.x=0\nmenu.width=100\nmenu.marker=menu_select.png\n"
                + "content.x=104\ncontent.width=200\ncontent.marker=row_select.png\n");
        image("panel.png", panel, 180);
        image("menu_select.png", menuBar, 16);
        image("row_select.png", rowBar, 16);
        image("close_button.png", 300, 16);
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
