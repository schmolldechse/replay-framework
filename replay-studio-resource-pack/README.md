# Dialogs with a resource pack

Minecraft dialogs show text and items, but no pictures of their own. This page describes how Replay Studio still draws complete interfaces: every picture is a character of a font. The first part applies to every resource pack. The second part shows how to add a picture and a dialog to Replay Studio.

## Pictures as characters

A font in `assets/<namespace>/font/<name>.json` assigns pictures to characters. Use characters from the range U+E000 to U+F8FF. It is reserved for own purposes, and no text contains them.

```json
{
  "providers": [
    {
      "type": "bitmap",
      "file": "my_pack:font/panel_left.png",
      "ascent": 7,
      "height": 90,
      "chars": ["\ue200"]
    },
    {
      "type": "space",
      "advances": {
        "\ue100": 1, "\ue101": 2, "\ue102": 4, "\ue103": 8, "\ue104": 16, "\ue105": 32, "\ue106": 64, "\ue107": 128, "\ue108": 256,
        "\ue120": -1, "\ue121": -2, "\ue122": -4, "\ue123": -8, "\ue124": -16, "\ue125": -32, "\ue126": -64, "\ue127": -128, "\ue128": -256
      }
    }
  ]
}
```

All sizes are in GUI units. At GUI scale 2 one unit is two pixels of the screen.

| Field | Meaning |
|---|---|
| `height` | Height of the picture on the screen. The width follows from the proportions of the file. |
| `ascent` | How far the picture reaches above the baseline of the text. With 7 it begins at the top of the line. A smaller or negative value moves it down. |
| `advances` | How far the text position moves. Negative values move it back. |

A component uses the font by its key:

```java
Component.text("\uE200").font(Key.key("my_pack", "gui")).color(NamedTextColor.WHITE)
```

White shows the original colors, because the client multiplies the picture with the color of the text. In item names and titles also turn off the italics and the shadow.

## Negative spaces

Text only runs to the right. To write something over a picture, the position has to go back. This is the purpose of the negative spaces. Each of them moves by a power of two, so a few characters produce every distance:

| Movement | Characters |
|---|---|
| 1 back | `\uE120` |
| 45 forward | 32 + 8 + 4 + 1 = `\uE105\uE103\uE102\uE100` |
| 331 back | 256 + 64 + 8 + 2 + 1 = `\uE128\uE126\uE123\uE121\uE120` |

A line with a background consists of these steps:

1. Write the characters of the background.
2. Go back to the start of the line.
3. Go forward to the position of the text and write it.
4. Fill up to the full width of the background.

Step 4 is necessary because the client centers every line of a dialog. If two lines have different widths, they do not lie exactly below each other.

## Rules of the client

| Rule | Consequence |
|---|---|
| A character is at most 256 pixels wide and high. | Cut larger pictures into tiles. With two pixels per unit a tile is at most 128 units wide. |
| After a picture the position moves by its width plus 1. | Go back by 1 between two tiles, otherwise a gap is visible. |
| The width ends at the last column that is not fully transparent. | Do not leave the right column of a tile empty. |
| Lines of text are 9 units high. | Make backgrounds a multiple of 9 high. |
| Later characters cover earlier ones, also from line to line. | Draw the whole background in the first line. Move its lower tiles down with a smaller `ascent`. |
| Only characters can be clicked, no spaces. | Use an almost transparent picture (alpha 1) as an invisible button. |
| A picture is sharp when its pixels match the GUI scale. | Draw with two pixels per unit for GUI scale 2, and check the result at 3 and 4. |

To write text in a font of its own, add a provider of the type `ttf`. The client draws it sharply at every scale. The server has to know the width of each letter in order to place the following text. Only include fonts whose license allows it, and add the license to the pack.

## Add a picture to Replay Studio

The pictures are drawn by code in `art/` with [Bun](https://bun.sh). `generated/` contains the result and is committed.

1. Declare the picture in `art/dialog/`. The size is in units and the drawing is SVG:

   ```ts
   sprite("star", 9, 9, `<path d="M4.5 0 6 3l3 .5-2 2 .5 3-3-1.5-3 1.5.5-3-2-2 3-.5z" fill="#fab219"/>`);
   ```

2. Draw and build:

   ```
   cd replay-studio-resource-pack/art
   bun install
   bun run render
   cd ../..
   ./gradlew :replay-studio-resource-pack:resourcePackZip
   ```

The build cuts large pictures into tiles, assigns the characters and writes the font. It also creates a list of all pictures and their widths for the plugin. It stops with a message when a picture breaks one of the rules above.

`button(...)` declares the background of a button, `overlay(...)` a part of the playback overlay, and `panel(...)` the background of a dialog.

## Add a dialog to Replay Studio

A background has named regions in which the plugin writes text. `x` and `width` are in units, `line` and `lines` count lines of 9 units:

```ts
panel("rename", 330, 90, {
  buttonWidth: 326,
  regions: {
    head: { x: 44, width: 276, line: 1, lines: 2 },
    body: { x: 14, width: 302, line: 5, lines: 5 },
  },
}, frame(0, 0, 330, 90) + tile(8, 5, "copy"));
```

In Java a dialog is a `Screen`. It names its background, fills the regions and adds the buttons:

```java
final class RenameScreen implements Screen<String> {

    @Override public String initialState(Player player) { return ""; }

    @Override public ComponentLike title(String name) { return key("replay-studio.gui.rename-window.title"); }

    @Override public String layout(String name) { return "rename"; }

    @Override public ComponentLike closeLabel(String name) { return key("replay-studio.gui.menu-close.button"); }

    @Override public void render(String name, Canvas canvas, Navigation.Actions<String> actions) {
        canvas.region("head").add(() -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.rename-heading.title")))));
    }

    @Override public void controls(String name, Controls controls, Navigation.Actions<String> actions) {
        controls.button(key("replay-studio.gui.menu-cancel.button"), ButtonStyle.PLAIN, (click, entered) -> click.back());
    }
}
```

The type parameter is the state of the dialog. `actions.change(...)` in a click handler changes it, and the dialog is drawn again. The spaces are calculated by the kit. `navigation.open(screen)` shows a dialog above the current one.

The texts are translations in `lang/en.properties` and `lang/de.properties`. The tests check that every key exists in both languages and is used.

Restart the server and load the new pack before you look at the result. Studio only accepts the pack it was built with.
