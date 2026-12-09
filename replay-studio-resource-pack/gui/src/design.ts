// The look of the Replay GUI, drawn as SVG: the dark palette of the viewer
// (replay-viewer/src/app.css). Sizes are in GUI units; render.ts turns them into pixels.

export const palette = {
  panel: "#131316", raised: "#18181b", sunken: "#09090b", page: "#0e0e10",
  ink: "#f0efec", ink2: "#c3c2b7", muted: "#98968f",
  line: "#2b2b2e", lineStrong: "#3a3a37",
  accent: "#a5a0f5", accentHover: "#bcb8f8", accentSubtle: "#26244a",
  tile: "#171533", tileEdge: "#4a4690",
  bad: "#d03b3b", badText: "#f08080", badTile: "#2a1618", badEdge: "#7d2b2b",
  warn: "#fab219", warnTile: "#2a2210", warnEdge: "#805e10",
  button: "#1f1f23",
};
const c = palette;

export interface Asset { width: number; height: number; svg: string }

// Icons are from Lucide (ISC), on a 24 unit grid. `solid` paths are filled instead of stroked.
const icons = {
  menu: `<path d="M4 7h16M4 12h16M4 17h10"/>`,
  refresh: `<path d="M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/>`,
  search: `<circle cx="11" cy="11" r="7.5"/><path d="m21 21-4.3-4.3"/>`,
  right: `<path d="m9 18 6-6-6-6"/>`,
  left: `<path d="m15 18-6-6 6-6"/>`,
  x: `<path d="M18 6 6 18M6 6l12 12"/>`,
  warn: `<path d="m21.7 18-8-14a2 2 0 0 0-3.5 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.7-3"/><path d="M12 9v4M12 17h.01"/>`,
  replay: `<path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"/><path d="M3 3v5h5"/><path fill="currentColor" stroke="none" d="M10 8.8v6.4a.6.6 0 0 0 .9.5l5.3-3.2a.6.6 0 0 0 0-1l-5.3-3.2a.6.6 0 0 0-.9.5z"/>`,
  play: `<path fill="currentColor" stroke="none" d="M7 4.5v15a1 1 0 0 0 1.5.9l12.5-7.5a1 1 0 0 0 0-1.8L8.5 3.6A1 1 0 0 0 7 4.5z"/>`,
};
type Icon = keyof typeof icons;

function icon(name: Icon, x: number, y: number, size: number, color: string): string {
  return `<g transform="translate(${x} ${y}) scale(${size / 24})" fill="none" stroke="${color}" color="${color}" `
    + `stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${icons[name]}</g>`;
}

/** A box whose border lies inside its size, like a CSS border. */
function box(x: number, y: number, w: number, h: number, r: number, fill: string, stroke: string): string {
  return `<rect x="${x + .5}" y="${y + .5}" width="${w - 1}" height="${h - 1}" rx="${Math.max(r - .5, 0)}" `
    + `fill="${fill}" stroke="${stroke}"/>`;
}

/** The mark of Logo.svelte: an R whose stem breaks for a rewind chevron. */
function logo(x: number, y: number, height: number): string {
  return `<g transform="translate(${x} ${y}) scale(${height / 128})" fill="none" stroke-width="12" `
    + `stroke-linecap="round" stroke-linejoin="round">`
    + `<path stroke="${c.ink}" d="M14 10V38M14 90V118M32 10H54C74 10 88 22 88 38C88 54 74 66 54 66H48M58 82L88 118"/>`
    + `<path stroke="${c.accent}" d="M40 40L14 64L40 88"/></g>`;
}

let gradients = 0;
/** A panel with its header band, drawn from x, y. */
function frame(x: number, y: number, w: number, h: number): string {
  const id = `h${gradients++}`;
  return `<defs><linearGradient id="${id}" x1="0" y1="0.3" x2="1" y2="0.7">`
    + `<stop offset="0" stop-color="#2f2c5e"/><stop offset="1" stop-color="${c.raised}"/></linearGradient>`
    + `<clipPath id="${id}c"><rect x="${x}" y="${y}" width="${w}" height="${h}" rx="6"/></clipPath></defs>`
    + `<g clip-path="url(#${id}c)"><rect x="${x}" y="${y}" width="${w}" height="${h}" fill="${c.panel}"/>`
    + `<rect x="${x}" y="${y}" width="${w}" height="36" fill="url(#${id})"/>`
    + `<rect x="${x}" y="${y + 36}" width="${w}" height="1" fill="${c.accent}" fill-opacity=".25"/></g>`
    + box(x, y, w, h, 6, "none", c.lineStrong);
}

function tile(x: number, y: number, name: Icon, kind: "plain" | "bad" = "plain", size = 26): string {
  const bad = kind === "bad";
  const r = size < 26 ? 4 : 5;
  const inner = size < 26 ? 12 : 16;
  return box(x, y, size, size, r, bad ? c.badTile : c.tile, bad ? c.badEdge : c.tileEdge)
    + icon(name, x + (size - inner) / 2, y + (size - inner) / 2, inner, bad ? c.badText : c.accent);
}

function iconButton(x: number, y: number, w: number, h: number, name: Icon, iconSize: number): string {
  return box(x, y, w, h, 4, c.button, c.lineStrong)
    + icon(name, x + (w - iconSize) / 2, y + (h - iconSize) / 2, iconSize, c.ink2);
}

const assets: Record<string, Asset> = {};
function add(name: string, width: number, height: number, body: string): void {
  assets[name] = {
    width, height,
    svg: `<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}" viewBox="0 0 ${width} ${height}">${body}</svg>`,
  };
}

add("panel_list", 476, 306,
  frame(0, 0, 140, 306) + logo(11, 5, 26)
  + box(6, 261, 128, 36, 5, c.accentSubtle, c.accent) + tile(12, 266, "search")
  + frame(146, 0, 330, 306) + tile(154, 5, "menu") + iconButton(444, 7, 22, 22, "refresh", 13)
  + box(270, 51, 200, 16, 4, c.sunken, c.line)
  + iconButton(211, 273, 36, 22, "left", 12) + iconButton(375, 273, 36, 22, "right", 12));
add("panel_detail", 330, 198, frame(0, 0, 330, 198) + tile(8, 5, "replay"));
add("panel_search", 330, 81, frame(0, 0, 330, 81) + tile(8, 5, "search"));
add("panel_delete", 330, 90, frame(0, 0, 330, 90) + tile(8, 5, "warn", "bad"));
add("admin_box", 310, 46,
  box(0, 0, 310, 46, 4, c.sunken, c.line) + `<rect x="0" y="0" width="3" height="46" rx="1.5" fill="${c.accent}"/>`);

add("icon_ok", 20, 20, tile(0, 0, "replay", "plain", 20));
add("icon_bad", 20, 20, tile(0, 0, "x", "bad", 20));
add("icon_old", 20, 20,
  box(0, 0, 20, 20, 4, c.warnTile, c.warnEdge) + icon("warn", 3.5, 3.5, 13, c.warn));

function playButton(name: string, on: boolean): void {
  const fill = on ? "url(#pb)" : "#202024";
  add(name, 25, 27,
    `<defs><linearGradient id="pb" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${c.accentHover}"/>`
    + `<stop offset="1" stop-color="${c.accent}"/></linearGradient></defs>`
    + box(0, 1, 25, 17, 4, fill, on ? c.accentHover : c.line)
    + icon("play", 7.5, 4.5, 10, on ? c.page : "#4a4a50"));
}
playButton("play_on", true);
playButton("play_off", false);

add("row_line", 306, 27, `<rect x="0" y="26" width="306" height="1" fill="#fff" fill-opacity=".055"/>`);
add("setting_on", 124, 27, box(0, 0, 124, 19, 5, c.accentSubtle, c.accent) + icon("right", 108, 5, 9, c.accent));
add("setting_off", 124, 27, box(0, 0, 124, 19, 4, "#1a1a1e", c.line) + icon("right", 108, 5, 9, c.muted));
add("tab_on", 48, 20, box(0, 7, 48, 13, 3, c.accentSubtle, c.accent));

// Rules of 2^k units: a line in the middle of a text line, for dividers of any width.
for (let k = 0; k < 9; k++) {
  add(`rule${k}`, 1 << k, 9, `<rect x="0" y="4" width="${1 << k}" height="1" fill="#fff" fill-opacity=".11"/>`);
}

// Labels of the client's buttons: the image goes behind the text.
const buttons = {
  plain: [c.button, c.lineStrong],
  primary: [c.accent, c.accentHover],
  danger: [c.bad, "#e87070"],
} as const;
for (const w of [472, 326]) {
  for (const [kind, [fill, edge]] of Object.entries(buttons)) {
    add(`btn_${kind}_${w}`, w, 16, box(0, 0, w, 16, 3, fill, edge));
  }
}

export { assets };
