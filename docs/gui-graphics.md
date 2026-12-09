# Graphics in Minecraft dialogs

The Replay Studio menus are Paper dialogs (`/replay list`). A dialog body can only show text and
items, so every graphic is a **glyph of a font** in the Studio resource pack, laid out with
negative spaces. This page says how the graphics are made and what to keep in mind. The kit that
places them is `studio.gui` in `replay-studio`; it has no reference to replays.

## How it fits together

```
replay-studio-resource-pack/gui/
  src/design.ts        the look, as SVG (palette, icons, every image with its size in units)
  render.ts            SVG -> PNG with resvg, at PIXELS pixels per unit
  *.png                the rendered images (committed)
  layout.properties    sizes, regions of the panels, sprites, buttons, typefaces
  fonts/               TrueType fonts with their licenses
```

1. `bun run render` (in `gui/`) draws the PNG files. It needs only Bun and runs the same on Windows,
   Linux and macOS: resvg is a prebuilt renderer, there is no browser and no system font involved.
   Commit the PNG files; the Gradle build never runs Bun.
2. `GuiPackGenerator` (Gradle task `generateGuiAssets`) cuts the PNG files into glyph tiles, writes
   `font/gui.json` for the pack and `gui-layout.properties` for the plugin. The plugin reads the
   manifest, so code and images cannot disagree about sizes or code points.
3. `Renderer` turns a `Canvas` of rows into one message: line 0 draws the panel, every row then
   places text and sprites on top of it.

To add a graphic: add it to `src/design.ts` (`add(name, width, height, svg)`), list it under
`sprites` (or `buttons`) in `layout.properties`, run `bun run render`, and use the name in a `Row`
(`withSprite`). To change a panel, change its SVG and, if the areas moved, the `regions` line of its
layout.

## Rules the client imposes

- **Units and pixels.** Sizes in `design.ts` are GUI units. Images are rendered with
  `PIXELS` pixels per unit (`scale` in `layout.properties`, both 2). At GUI scale 2 one unit is two
  screen pixels, so every image pixel lands on exactly one screen pixel and stays sharp. At another
  GUI scale the client has to stretch the image and it softens.
- **256 pixels per glyph.** The client's glyph atlas is 256 pixels wide. The generator cuts larger
  images into tiles of at most `256 / scale` units and closes the seams. Tall tiles are whole lines.
- **Lines are 9 units high.** Text and everything that sits on a line follows this grid. A panel
  must be a whole number of lines tall; its regions are given in lines.
- **Every line is exactly one unit wider than the panel.** The client centres lines, so the width
  of all lines must be equal or the panel shears.
- **An image advances one unit more than it is wide**, and the client keeps two units free around
  a button label. The kit accounts for both; do not shift by hand.
- **The last pixel column of a tile must not be fully transparent.** The client takes a glyph's
  width from it. The generator refuses such images. Draw an edge, not a transparent margin.
- **Draw with a 1 unit border inside the image**, not outside it, or the antialiased edge is cut.
- **No pack override of `minecraft:` sprites.** The pack keeps the vanilla look of the dialog frame.

## Text and fonts

- Text in the default font is measured by `TextMetrics` in whole units. Characters whose width is
  not known are replaced by `?`, since a wrong width shifts the line.
- The identity (`Management` next to the mark) is set in **Inter Bold**, a TrueType font of the pack
  (`font/brand.json`, SIL OFL 1.1; the license ships in the pack under `licenses/`). It is the
  closest free match to the viewer's `system-ui` look and, unlike text in an image, the client
  rasterises it sharply at every GUI scale and it can be translated.
- A typeface is declared in `layout.properties` (`typefaces`, `<name>.file`, `.size`,
  `.oversample`, `.shift`). The generator measures the glyph widths with the JDK and writes them to
  the manifest, so that `TextMetrics` knows where a text in that font ends. Set the font on a
  component with `.font(Key.key("replay_studio", "<name>"))`.
- `size` is the em in units. The baseline of text sits 7 units below the top of its line; use
  `shift` (positive moves down) to place it. Keep `oversample` at 4 or more, or edges alias.

## Checklist for a new graphic

1. Sizes are whole units and fit the line grid; edges are inside the image.
2. No glyph tile wider than `256 / scale` units; right pixel column not transparent.
3. `bun run render`, then `gradlew :replay-studio-resource-pack:resourcePackZip` runs the generator
   and its checks.
4. Look at it in the game at GUI scale 2, then at 3 and 4.
