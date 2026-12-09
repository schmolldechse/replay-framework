# Styleguide

The viewer and the in-game messages of Replay Studio share one visual
identity. Its values are in `src/app.css`.

- **Logo.** An "R" whose stem breaks for a rewind chevron, the skip-back
  symbol of media players, drawn with one stroke width and round ends. The
  accent of the chevron follows the theme; the favicon is the mark in white
  on an accent tile.
- **Theme.** Light and dark, chosen by the system setting or by the theme
  button. Surfaces, ink, lines and the accent are CSS custom properties.
- **Data colors.** Track kinds keep one color everywhere, in this order:
  `GLOBAL` blue, `WORLD` orange, `STATE` aqua, `BLOCK_STATE` yellow. The order
  keeps neighbours apart for protanopia and deuteranopia in both themes.
- **Status.** The status colors (healthy, warning, stall, failure) are
  reserved. A status always appears with an icon and a label.
- **In game.** The prefix, colors and hover texts of the messages of
  [Replay Studio](../../replay-studio/README.md#colors) use the accent and
  the status meanings. Minecraft shows any RGB color, so the chat uses colors
  that reach a contrast of 4.5 : 1 on its dark background.
