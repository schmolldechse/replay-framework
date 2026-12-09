// Labels of the client's dialog buttons; the image lies behind the button's text.
import { palette as c } from "../kit/palette.ts";
import { box } from "../kit/shapes.ts";
import { BUTTON_HEIGHT, button } from "../kit/pack.ts";

const styles = {
  plain: [c.button, c.lineStrong],
  primary: [c.accent, c.accentHover],
  danger: [c.bad, "#e87070"],
} as const;

// every button width a layout asks for (render.ts checks that none is missing)
for (const width of [472, 326, 105]) {
  for (const [style, [fill, edge]] of Object.entries(styles)) {
    button(`btn_${style}_${width}`, width, box(0, 0, width, BUTTON_HEIGHT, 3, fill, edge));
  }
}
