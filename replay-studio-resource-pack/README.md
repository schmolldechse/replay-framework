# Replay Studio resource pack

The resource pack players load for Replay Studio. This module holds the graphics, the tool that
draws them and the generator that turns them into the pack.

```
art/                  the graphics as code (Bun project)
  kit/                shared by all graphics: palette, icons, shapes, the register (pack.ts)
  icons/              one SVG file per icon (Lucide), read by kit/icons.ts
  dialog/             the replay dialogs: panels with their text areas, sprites, buttons, typefaces
  overlay/            the pieces of the playback overlay: band, state icons, track
  items/              the textures of the playback items, drawn from the icons
  fonts/              TrueType fonts with their licenses
  render.ts           draws everything into generated/
generated/            the rendered PNG files and pack.json (committed)
src/main/java/        PackGenerator: generated/ -> fonts of the pack and the plugin's manifest
src/main/resources/   item models and item definitions by hand; the item textures are written by render.ts
  licenses/           license texts that ship in the pack (the framework and Lucide)
```

## Workflow

1. Change or add a graphic in `art/`. Every graphic is declared once, with its size:
   `sprite(name, width, height, svg)`, `button(name, width, svg)`, or
   `panel(name, width, height, { regions, buttonWidth }, svg)` for a dialog background, which names
   the areas that hold text next to the boxes it draws, or `overlay(name, width, svg)` for a piece of
   the playback overlay (always 18 units high), or `spinner(name, width, svg)` for a frame that a
   title shows in the middle of the screen. An icon is a file `icons/<name>.svg`.
2. In `art/`, run `bun install` once, then `bun run render`. It writes the PNG files and
   `generated/pack.json`. It runs the same on Windows, Linux and macOS: resvg renders the SVG,
   without a browser and without system fonts, so everyone gets the same pixels.
3. Commit `generated/`. The Gradle build reads it and needs no Bun:
   `gradlew :replay-studio-resource-pack:resourcePackZip` runs `PackGenerator`, which cuts the
   images into glyphs, writes the fonts and the manifest the plugin reads, and refuses images that
   break the rules below.
4. Look at the result in the game at GUI scale 2, then at 3 and 4.

## Graphics in Minecraft dialogs

A dialog (Java Edition 1.21.6 and later) shows only text and items in its body. Every other
graphic must therefore be **a glyph of a font** of the resource pack, and a screen is one text
component that places those glyphs with spaces.

**How a screen is put together**

- A `bitmap` font provider maps a character, usually from the Private Use Area (U+E000 and
  up), to an image. `height` is its height on screen in GUI units, `ascent` how far it reaches
  above the baseline; a negative ascent hangs it lower.
- A `space` provider maps characters to advances only, positive or negative. With spaces of 1, 2,
  4, ... units in both directions, any position can be reached, and drawing a glyph and stepping
  back lets several glyphs overlap.
- Text on a line follows a grid of **9 units**; its baseline is 7 units below the top of the line.
  Backgrounds and boxes should be planned in whole lines.
- The client centres every line of a plain message. All lines of a screen must have exactly the
  same width, or the drawing shears.
- Click and hover events work on any glyph that is drawn. Spaces cannot be clicked; an image with
  almost transparent pixels (alpha 1) can, so it serves as an invisible button.

**Limits of the client**

- **256 pixels per glyph.** Larger images do not show (an empty box appears). Cut them into tiles
  of at most `256 / scale` units and draw them back to back.
- **A glyph advances one unit more than it is wide.** Step back one unit between tiles, or a seam
  shows.
- **The width of a glyph is its last column that is not fully transparent.** A tile whose right
  pixel column is empty is drawn narrower than it is. Draw an edge there, not a margin.
- **Later glyphs are drawn over earlier ones**, also across lines. Draw a large background on the
  first line, with lower parts hung lower by their ascent, so that what later lines place stays
  on top.
- **Labels of dialog buttons** are drawn with 2 free units on each side; a picture behind a label
  must fit into the button minus those.
- **Sharpness depends on the GUI scale.** An image of `s` pixels per unit is sharp at GUI scale `s`
  (one image pixel per screen pixel) and is stretched at other scales. This pack uses 2.
- **Do not override `minecraft:` textures** for a look of your own; other screens use them too.

**Drawing**

- Measure in GUI units and scale only when rendering. Keep borders inside a shape (as with CSS
  `box-sizing: border-box`), or the antialiased edge is cut off at the image border.
- Render vectors (SVG) with a proper renderer instead of drawing pixels by hand; downscaling a
  larger bitmap blurs edges and thickens line ends.

**Text in another font**

- A `ttf` provider draws text in a TrueType or OpenType font: `file` (below `font/`), `size`
  (the em in units), `oversample` (rasterisation per unit; 4 or more keeps edges smooth) and
  `shift` ([x, y] in units, positive y down). Kerning and ligatures are ignored.
- The client rasterises such text sharply at every GUI scale, unlike text baked into an image,
  and it stays translatable.
- The server must know how wide the text is, to place what follows. The generator measures every
  glyph and writes the widths into the manifest.
- The client takes a static font. Take the weight you need from a variable font and cut it to the
  characters in use, which also keeps the pack small (`pip install fonttools`):
  `python -m fontTools.varLib.instancer Font.ttf wght=700 -o bold.ttf`, then
  `python -m fontTools.subset bold.ttf --unicodes="U+0020-007E,U+00A0-00FF" --layout-features="" --no-hinting --output-file=Font-Bold.ttf`.
- Ship the font's license with the pack, and use only fonts whose license allows that (for
  example the SIL Open Font License). System fonts such as Segoe UI or SF Pro may not be shipped.

## Checklist for a new graphic

1. Sizes are whole units; a panel is whole lines high; its regions lie inside it.
2. Borders lie inside the image; the right pixel column of every tile is not transparent.
3. `bun run render`, then the Gradle build; both check the rules above.
4. Looked at in the game at GUI scale 2, 3 and 4.
