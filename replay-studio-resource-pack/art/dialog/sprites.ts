// Images that rows of the replay dialogs place on a line.
import { icon } from "../kit/icons.ts";
import { palette as c } from "../kit/palette.ts";
import { box, gradient, rule, tile } from "../kit/shapes.ts";
import { LINE, sprite } from "../kit/pack.ts";

for (const [name, height] of [["admin_box_1", 28], ["admin_box_2", 37]] as const) {
  sprite(name, 310, height,
    box(0, 0, 310, height, 4, c.sunken, c.line) + `<rect x="0" y="0" width="3" height="${height}" rx="1.5" fill="${c.accent}"/>`);
}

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
// The sort is one track with a bar set into it for the chosen value and thin dividers between the
// others. The images are two lines high and hang from the line above the text, so that they reach
// two units above it. Bars of any width are put together from ends and fills of 2^k units.
for (const [name, fill, edge, y, h] of [["tab", c.accentSubtle, c.accent, 7, 10], ["tabo", c.sunken, "#55555b", 7, 10], ["tabb", c.badTile, c.badEdge, 7, 10]] as const) {
  const bar = (x: number, w: number) => box(x, y, w, h, h / 3, fill, edge);
  sprite(`${name}l`, 4, 18, bar(0, 12));
  sprite(`${name}r`, 4, 18, bar(-8, 12));
  for (let k = 0; k < 9; k++) sprite(`${name}m${k}`, 1 << k, 18, bar(-4, (1 << k) + 8));
}
sprite("tabd", 1, 18, `<rect x="0" y="9" width="1" height="6" fill="#55555b"/>`);

// dividers of any width, put together from 2^k units
for (let k = 0; k < 9; k++) sprite(`rule${k}`, 1 << k, LINE, rule(0, 4, 1 << k, .11));

// the icon in front of a setting, two lines high and hung from the line above the text, so that it
// sits level with it; the faint background keeps the client from dropping the empty last column
for (const name of ["sort", "period", "length", "status"] as const) {
  sprite(`ic_${name}`, 10, 18, `<rect width="10" height="18" fill="#fff" fill-opacity=".02"/>` + icon(name, 0.5, 8, 9, c.muted));
}
