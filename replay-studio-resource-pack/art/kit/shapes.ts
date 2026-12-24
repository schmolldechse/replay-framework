// Building blocks drawn in SVG. All measures are GUI units.
import { icon, type Icon } from "./icons.ts";
import { palette as c } from "./palette.ts";

/** A box whose 1 unit border lies inside its size, like a CSS border, so no edge is cut off. */
export function box(x: number, y: number, w: number, h: number, r: number, fill: string, stroke: string): string {
  return `<rect x="${x + .5}" y="${y + .5}" width="${w - 1}" height="${h - 1}" rx="${Math.max(r - .5, 0)}" `
    + `fill="${fill}" stroke="${stroke}"/>`;
}

/** A line of 1 unit across the given width. */
export function rule(x: number, y: number, w: number, opacity: number): string {
  return `<rect x="${x}" y="${y}" width="${w}" height="1" fill="#fff" fill-opacity="${opacity}"/>`;
}

/** The mark of replay-viewer/src/lib/components/Logo.svelte: an R whose stem breaks for a rewind chevron. */
export function logo(x: number, y: number, height: number): string {
  return `<g transform="translate(${x} ${y}) scale(${height / 128})" fill="none" stroke-width="12" `
    + `stroke-linecap="round" stroke-linejoin="round">`
    + `<path stroke="${c.ink}" d="M14 10V38M14 90V118M32 10H54C74 10 88 22 88 38C88 54 74 66 54 66H48M58 82L88 118"/>`
    + `<path stroke="${c.accent}" d="M40 40L14 64L40 88"/></g>`;
}

let ids = 0;
/** A unique id for gradients and clip paths within one image. */
export function id(prefix: string): string {
  return `${prefix}${ids++}`;
}

/** A vertical or diagonal gradient between two colours. */
export function gradient(name: string, from: string, to: string, diagonal = false): string {
  const [x1, y1, x2, y2] = diagonal ? [0, .3, 1, .7] : [0, 0, 0, 1];
  return `<linearGradient id="${name}" x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}">`
    + `<stop offset="0" stop-color="${from}"/><stop offset="1" stop-color="${to}"/></linearGradient>`;
}

/** A card with a 36 unit header band, as the viewer draws its panels. */
export function frame(x: number, y: number, w: number, h: number, bandHeight = 36): string {
  const band = id("band"), clip = id("clip");
  return `<defs>${gradient(band, c.header, c.raised, true)}`
    + `<clipPath id="${clip}"><rect x="${x}" y="${y}" width="${w}" height="${h}" rx="6"/></clipPath></defs>`
    + `<g clip-path="url(#${clip})"><rect x="${x}" y="${y}" width="${w}" height="${h}" fill="${c.panel}"/>`
    + `<rect x="${x}" y="${y}" width="${w}" height="${bandHeight}" fill="url(#${band})"/>`
    + `<rect x="${x}" y="${y + bandHeight}" width="${w}" height="1" fill="${c.accent}" fill-opacity=".25"/></g>`
    + box(x, y, w, h, 6, "none", c.lineStrong);
}

/** A square tile with an icon, accent or alarm coloured. */
export function tile(x: number, y: number, name: Icon, tone: "accent" | "bad" = "accent", size = 26): string {
  const bad = tone === "bad";
  const inner = size < 26 ? 12 : 16;
  return box(x, y, size, size, size < 26 ? 4 : 5, bad ? c.badTile : c.tile, bad ? c.badEdge : c.tileEdge)
    + icon(name, x + (size - inner) / 2, y + (size - inner) / 2, inner, bad ? c.badText : c.accent);
}

/** A neutral button with a centred icon. */
export function iconButton(x: number, y: number, w: number, h: number, name: Icon, iconSize: number): string {
  return box(x, y, w, h, 4, c.button, c.lineStrong)
    + icon(name, x + (w - iconSize) / 2, y + (h - iconSize) / 2, iconSize, c.ink2);
}
