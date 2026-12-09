package dev.voldechse.replayframework.studio.pack;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Cuts an image into tiles the client can draw: none larger than its glyph atlas, tall tiles whole
 * lines high, so that the rows of tiles can hang from the first line of a panel.
 */
final class ImageTiler {

    /** A piece of an image. {@code row} and {@code column} count tiles. */
    record Tile(int row, int column, int y, BufferedImage pixels) {
    }

    /**
     * @param tileHeight height of a row of tiles in units
     * @param rows the tiles, row by row
     */
    record Tiled(int width, int height, int tileHeight, List<List<Tile>> rows) {

        int count() {
            return rows.stream().mapToInt(List::size).sum();
        }
    }

    private ImageTiler() {
    }

    static Tiled cut(String name, BufferedImage image, int scale) {
        PackManifest.require(image.getWidth() % scale == 0 && image.getHeight() % scale == 0,
                name + " must be a multiple of " + scale + " pixels in both directions");
        int width = image.getWidth() / scale;
        int height = image.getHeight() / scale;
        int limit = Glyphs.ATLAS_PIXELS / scale;
        int tallest = Math.max(1, limit / Glyphs.LINE) * Glyphs.LINE;
        int columns = (width + limit - 1) / limit;
        int rowCount = height <= limit ? 1 : (height + tallest - 1) / tallest;
        int tileWidth = (width + columns - 1) / columns;
        int tileHeight = rowCount == 1 ? height : roundUp((height + rowCount - 1) / rowCount, Glyphs.LINE);
        PackManifest.require(tileHeight <= limit, name + " is too tall");
        List<List<Tile>> rows = new ArrayList<>();
        for (int row = 0; row < rowCount; row++) {
            List<Tile> tiles = new ArrayList<>();
            for (int column = 0; column < columns; column++) {
                int x = column * tileWidth;
                int y = row * tileHeight;
                int w = Math.min(tileWidth, width - x);
                int h = Math.min(tileHeight, height - y);
                BufferedImage pixels = new BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_ARGB);
                pixels.getGraphics().drawImage(image.getSubimage(x * scale, y * scale, w * scale, h * scale), 0, 0, null);
                requireRightEdge(pixels, name);
                tiles.add(new Tile(row, column, y, pixels));
            }
            rows.add(tiles);
        }
        return new Tiled(width, height, tileHeight, rows);
    }

    /** The client takes a glyph's width from its last column that is not fully transparent. */
    private static void requireRightEdge(BufferedImage tile, String name) {
        int column = tile.getWidth() - 1;
        for (int y = 0; y < tile.getHeight(); y++) {
            if (tile.getRGB(column, y) >>> 24 != 0) {
                return;
            }
        }
        throw new IllegalArgumentException(name + " must not be fully transparent in the last column of a tile");
    }

    private static int roundUp(int value, int step) {
        return (value + step - 1) / step * step;
    }
}
