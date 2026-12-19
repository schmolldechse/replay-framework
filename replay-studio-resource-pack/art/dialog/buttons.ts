// Labels of the client's dialog buttons; the image lies behind the button's text.
import { palette as c } from "../kit/palette.ts";
import { icon } from "../kit/icons.ts";
import { box } from "../kit/shapes.ts";
import { BUTTON_HEIGHT, button } from "../kit/pack.ts";

const styles = {
  plain: [c.button, c.lineStrong],
  primary: [c.accentSubtle, c.accent],
  danger: [c.bad, "#e87070"],
} as const;

// every button width a layout asks for (render.ts checks that none is missing)
for (const width of [472, 326, 135, 105]) {
  for (const [style, [fill, edge]] of Object.entries(styles)) {
    button(`btn_${style}_${width}`, width, box(0, 0, width, BUTTON_HEIGHT, 3, fill, edge));
  }
}

// The icon in front of the text of a button, which the plugin puts next to the text: bi_<icon>.
// The faint background keeps the client from dropping the empty last column.
for (const name of ["search", "reset", "back", "play", "trash"] as const) {
  button(`bi_${name}`, 10, `<rect width="10" height="${BUTTON_HEIGHT}" fill="#fff" fill-opacity=".02"/>`
    + icon(name, 0.5, (BUTTON_HEIGHT - 9) / 2, 9, name === "trash" ? "#fff" : c.ink2));
}
