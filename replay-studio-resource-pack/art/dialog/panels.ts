// The backgrounds of the replay dialogs, each with the areas the plugin fills with text.
// A region is { x, width } in units from the panel's left edge and { line, lines } in text lines.
import { icon } from "../kit/icons.ts";
import { iconButton, box, frame, logo, tile } from "../kit/shapes.ts";
import { palette as c } from "../kit/palette.ts";
import { panel } from "../kit/pack.ts";

const WIDE = 472;   // buttons below the list
const NARROW = 326; // buttons below the smaller dialogs
const head = { x: 44, width: 276, line: 1, lines: 2 };

panel("list", 476, 306, {
  buttonWidth: WIDE,
  regions: {
    brand: { x: 36, width: 98, line: 1, lines: 2 },
    filters: { x: 6, width: 128, line: 5, lines: 18 },
    search: { x: 6, width: 128, line: 29, lines: 4 },
    head: { x: 189, width: 279, line: 1, lines: 2 },
    sort: { x: 154, width: 314, line: 5, lines: 4 },
    items: { x: 152, width: 318, line: 9, lines: 21 },
    pager: { x: 152, width: 318, line: 31, lines: 1 },
  },
},
  // sidebar: mark, filters, search card
  frame(0, 0, 140, 306) + logo(11, 5, 26)
  + box(6, 261, 128, 36, 5, c.accentSubtle, c.accent) + tile(12, 266, "search")
  // main: header, sort track, pager
  + frame(146, 0, 330, 306) + tile(154, 5, "menu") + iconButton(444, 7, 22, 22, "refresh", 13)
  + icon("sort", 157, 53.5, 10, c.muted)

  + iconButton(211, 273, 36, 22, "left", 12) + iconButton(375, 273, 36, 22, "right", 12));

panel("detail", 330, 198, {
  buttonWidth: NARROW,
  regions: { head, facts: { x: 14, width: 302, line: 5, lines: 12 }, admin: { x: 14, width: 310, line: 17, lines: 5 } },
}, frame(0, 0, 330, 198) + tile(8, 5, "replay"));

panel("search", 330, 153, {
  buttonWidth: 105,   // three buttons next to each other: 3 * (105 + 4) + 4 = the panel
  columns: 3,
  regions: { head, body: { x: 14, width: 302, line: 5, lines: 11 } },
}, frame(0, 0, 330, 153) + tile(8, 5, "search"));

panel("delete", 330, 90, {
  buttonWidth: NARROW,
  regions: { head, body: { x: 14, width: 302, line: 5, lines: 5 } },
}, frame(0, 0, 330, 90) + tile(8, 5, "warn", "bad"));
