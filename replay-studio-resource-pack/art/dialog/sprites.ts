// Images that rows of the replay dialogs place on a line.
import { icon } from "../kit/icons.ts";
import { palette as c } from "../kit/palette.ts";
import { box, gradient, rule, tile } from "../kit/shapes.ts";
import { LINE, sprite } from "../kit/pack.ts";

sprite("admin_box", 310, 46,
  box(0, 0, 310, 46, 4, c.sunken, c.line) + `<rect x="0" y="0" width="3" height="46" rx="1.5" fill="${c.accent}"/>`);

// status of a replay in the list
sprite("icon_ok", 20, 20, tile(0, 0, "replay", "accent", 20));
sprite("icon_bad", 20, 20, tile(0, 0, "x", "bad", 20));
sprite("icon_old", 20, 20, box(0, 0, 20, 20, 4, c.warnTile, c.warnEdge) + icon("warn", 3.5, 3.5, 13, c.warn));

// play button of a row, 3 lines high
sprite("play_on", 25, 27, `<defs>${gradient("pb", c.accentHover, c.accent)}</defs>`
  + box(0, 1, 25, 17, 4, "url(#pb)", c.accentHover) + icon("play", 7.5, 4.5, 10, c.page));
sprite("play_off", 25, 27, box(0, 1, 25, 17, 4, "#202024", c.line) + icon("play", 7.5, 4.5, 10, "#4a4a50"));

sprite("row_line", 306, 27, rule(0, 26, 306, .055));

// a value of a filter: a ring in front of the text, a bar around the chosen one. The image is two
// lines high and hangs from the line above its value, so that the bar reaches one unit above the value.
// The unchosen one has a barely visible background, as the client needs a pixel in the last column.
const ring = (on: boolean) => `<circle cx="7" cy="12.5" r="2.4" fill="none" stroke="${on ? c.accent : c.lineStrong}"/>`
  + (on ? `<circle cx="7" cy="12.5" r="1.1" fill="${c.accent}"/>` : "");
sprite("option_on", 128, 18, box(0, 8, 128, 9, 3, c.accentSubtle, c.accent) + ring(true));
sprite("option_off", 128, 18, `<rect y="8" width="128" height="9" rx="3" fill="#fff" fill-opacity=".025"/>` + ring(false));
// the bar behind a tab, two lines high and hung from the line above its text, so that it reaches
// two units above the text: "tab" for the chosen one, "tabo" for the others. Any width is put
// together from the ends and fills of 2^k units.
for (const [name, fill, edge] of [["tab", c.accentSubtle, c.accent], ["tabo", "#222226", "#55555b"]]) {
  const bar = (x: number, w: number) => box(x, 7, w, 10, 3, fill, edge);
  sprite(`${name}l`, 4, 18, bar(0, 12));
  sprite(`${name}r`, 4, 18, bar(-8, 12));
  for (let k = 0; k < 8; k++) sprite(`${name}m${k}`, 1 << k, 18, bar(-4, (1 << k) + 8));
}

// dividers of any width, put together from 2^k units
for (let k = 0; k < 9; k++) sprite(`rule${k}`, 1 << k, LINE, rule(0, 4, 1 << k, .11));
