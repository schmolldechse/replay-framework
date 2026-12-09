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

// filter settings: a box of 19 units whose middle is the middle of the text on the second line
sprite("setting_on", 124, 27, box(0, 3, 124, 19, 5, c.accentSubtle, c.accent) + icon("right", 108, 8, 9, c.accent));
sprite("setting_off", 124, 27, box(0, 3, 124, 19, 4, "#1a1a1e", c.line) + icon("right", 108, 8, 9, c.muted));
sprite("tab_on", 48, 20, box(0, 7, 48, 13, 3, c.accentSubtle, c.accent));

// dividers of any width, put together from 2^k units
for (let k = 0; k < 9; k++) sprite(`rule${k}`, 1 << k, LINE, rule(0, 4, 1 << k, .11));
