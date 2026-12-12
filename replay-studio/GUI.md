# The dialog kit of Replay Studio

The package `dev.voldechse.replayframework.studio.gui` draws screens as Minecraft dialogs on a
background of the resource pack. A screen describes lines of text; the kit places them on the
panel, makes them clickable and keeps the navigation. The graphics and the way they become glyphs
are described in the [resource pack](../replay-studio-resource-pack/README.md).

## A screen

A `Screen<S>` holds no state of its own. The state `S`, best an immutable record, is passed in, so
one instance serves every player.

| Method | What it does |
|---|---|
| `initialState(player)` | the state a newly opened screen starts with |
| `load(state)` | fetches what `render` needs; runs off the server thread before every drawing |
| `title(state)` | the title of the dialog |
| `layout(state)` | the name of the panel (a `panel(...)` in `art/dialog/panels.ts`) |
| `render(state, canvas, actions)` | fills the regions of the panel |
| `controls(state, controls, actions)` | the client's inputs and buttons below the panel |
| `closeLabel(state)` | the label of the button that closes everything |

`Navigation` opens another screen above (`open`), replaces the current one (`replace`), goes
`back`, `close`s everything or `defer`s the next drawing until some work is done. A click handler
that only changes the state uses `actions.change(state -> ...)`; the screen is drawn again after
every click.

`ReplayListScreen` is the largest screen and `ReplayDetailScreen` a small one to start from.

## Regions, rows and elements

A panel names its **regions**: areas of a given width and number of lines, placed in units from
the left and in lines from the top. `canvas.region("name")` returns one, `add(...)` fills it from
top to bottom and fails when a region is full, so long lists are paged by `remaining()`.

A **row** is one line made of segments. A `Segment` has a width (fixed, `natural()` for its text
or the rest of the line), an alignment, a padding, a tooltip and a click, which either runs an
action (`onClick`) or puts text on the clipboard (`copying`). A row can also carry **sprites**:
images of the pack that hang from a line, for example the bar behind a text (`withBar`), a mark at
the end of a segment (`withMark`) or a box behind several lines (`withSprite`).

An **element** is anything that turns into rows. The kit has:

| Element | What it is |
|---|---|
| `Block` | rows that belong together, such as a card |
| `Heading` | a title with a thin line to the right edge or to a count |
| `Entry` | a clickable line with a tooltip |
| `Track` | values next to each other in one bar, the chosen one raised |
| `Setting` | an icon, a bold title, a description and the values of a `Track` at its right |

Implement `Element` for something of your own; it is a single method.

## Inputs and buttons

Only the client's own buttons carry the value of an input to the server. A click on a row of the
panel draws the screen anew and text that was only typed is lost, so a screen with a field has the
filters above and the field with its buttons at the end. A button has a `ButtonStyle` (`PRIMARY`,
`PLAIN`, `DANGER`) and an optional icon, which is the pack image `bi_<icon>`. The widths of the
buttons come from the layout; every width needs its images in the pack, and the render step fails
when one is missing.

## Texts

- Every text is a translation under `replay-studio.gui.<subject>.<role>` in `en.properties` and
  `de.properties`. The key stands as a literal in the Java code; `StudioTranslationsTest` checks
  that every used key exists and every key is used.
- Texts are measured on the server to place them, so only translations the server knows can be
  used, and the widths of German and English texts must both fit their segment.
- The text uses the font of Minecraft. The pack's own typeface only draws the identity (the mark
  and the headings of the brand).

## Adding a screen

1. Draw a panel in `art/dialog/panels.ts` with the regions it needs and run `bun run render`
   (see the pack's workflow). A panel is a whole number of lines of 9 units high.
2. Add the sprites and button widths it uses, in the same folder.
3. Write the screen: state, `render`, `controls`.
4. Add the texts in both languages.
5. Restart the server after the pack or the plugin changed and wait until the client has loaded
   the pack before opening the dialog; the server reads the pack's hash only at startup.

## Lines outside dialogs

`Strip` puts the images of the pack on one line of text, which is how the playback overlay of the
action bar is made (`PlaybackStatusLayout`). `image` and `bar` place a piece at an x position from
the start of the line and leave the cursor where it was, so pieces can lie under a text. The
pieces of the overlay are the images of the kind `overlay`, 18 units high, so that the text sits
in their upper half. The frames of the loading spinner are the images of the kind `spinner`: a
title shows one as its subtitle, and their ascent puts the drawing in the middle of the screen.
