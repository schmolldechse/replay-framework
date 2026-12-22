# Styleguide

The viewer and the in-game messages of Replay Studio share one visual
identity. Its values are in `src/app.css`.

- **Logo.** An "R" whose stem breaks for a rewind chevron, the skip-back
  symbol of media players, drawn with one stroke width and round ends. The
  chevron has the accent color; the favicon is the mark in white
  on an accent tile.
- **Theme.** Dark only. Surfaces, ink, lines, the accent, status and data
  colors are CSS custom properties, offered to Tailwind through `@theme`.
- **Type.** Outfit for headings and the brand, Source Sans 3 for the interface,
  IBM Plex Mono for numbers, ids and packet names. The fonts are served by the
  viewer itself.
- **Shape.** Three radii: `mark` (2px), `control` (6px) and `panel` (10px).
- **Styles.** Tailwind CSS 4 provides the reset and the tokens. `src/app.css`
  holds tokens, element defaults and a few text helpers; it has no rules for
  components. They style themselves in their `<style>` block with `var(--…)`.
- **Data colors.** Track kinds keep one color everywhere, in this order:
  global blue, world orange, subject aqua, container yellow, terrain pink. The
  order keeps neighbours apart for protanopia and deuteranopia. A kind the
  viewer does not know is gray.
- **Status.** The status colors (healthy, warning, stall, failure) are
  reserved. A status always appears with an icon and a label.
- **In game.** The prefix, colors and hover texts of the messages of
  [Replay Studio](../../replay-studio/README.md#colors) use the accent and
  the status meanings. Minecraft shows any RGB color, so the chat uses colors
  that reach a contrast of 4.5 : 1 on its dark background.
