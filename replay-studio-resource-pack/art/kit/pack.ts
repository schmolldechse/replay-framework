// The register of everything the pack holds. Graphics declare themselves here once, with their
// size and, for panels, the areas that hold text. The script render.ts writes the images and
// pack.json from it, so the Java generator and the plugin read the same measures as the drawing
// uses.

/** The namespace of the pack's assets. */
export const NAMESPACE = "replay_studio";
/** Pixels per GUI unit in the images. 2 is sharp at GUI scale 2. */
export const SCALE = 2;
/** Height of a text line in units. */
export const LINE = 9;
/** Height of a label of the client's dialog buttons. */
export const BUTTON_HEIGHT = 16;
/** Height of a piece of the playback overlay: a line of text with room above and below. */
export const OVERLAY_HEIGHT = 18;
const SPINNER_HEIGHT = 21;

export type Kind = "panel" | "sprite" | "button" | "overlay" | "spinner";

export interface Image { name: string; kind: Kind; width: number; height: number; scale?: number; svg: string }

/** An area of a panel that holds rows of text: x and width in units, line and lines in text lines. */
export interface Region { x: number; width: number; line: number; lines: number }

export interface Layout { name: string; panel: string; regions: Record<string, Region>; buttonWidth: number; columns: number }

export interface Typeface {
  name: string;
  /** TrueType or OpenType file, relative to art/. */
  file: string;
  /** Its license, which ships in the pack. */
  license: string;
  /** The em in units. */
  size: number;
  /** Rasterisation per unit. 4 or more keeps edges smooth. */
  oversample: number;
  /** [x, y] in units. Positive y moves down. */
  shift: [number, number];
}

export const images: Image[] = [];
export const layouts: Layout[] = [];
export const typefaces: Typeface[] = [];

function image(name: string, kind: Kind, width: number, height: number, body: string, scale?: number): void {
  if (images.some(other => other.name === name)) throw new Error(`Image ${name} is declared twice`);
  if (!Number.isInteger(width) || !Number.isInteger(height)) throw new Error(`${name} must be whole units`);
  images.push({
    name, kind, width, height, scale,
    svg: `<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}" `
      + `viewBox="0 0 ${width} ${height}">${body}</svg>`,
  });
}

/** An image that rows draw on a line, behind their text. */
export function sprite(name: string, width: number, height: number, body: string): void {
  image(name, "sprite", width, height, body);
}

/** The label of a client's dialog button, drawn behind its text. */
export function button(name: string, width: number, body: string): void {
  image(name, "button", width, BUTTON_HEIGHT, body);
}

/** A dialog background with the areas that hold text and the width of the buttons below it. */
export function panel(name: string, width: number, height: number,
    options: { regions: Record<string, Region>; buttonWidth: number; columns?: number }, body: string): void {
  if (height % LINE !== 0) throw new Error(`Panel ${name} must be whole lines of ${LINE} units high`);
  for (const [area, r] of Object.entries(options.regions)) {
    if (r.x + r.width > width || r.line + r.lines > height / LINE) {
      throw new Error(`Region ${area} lies outside panel ${name}`);
    }
  }
  image(`panel_${name}`, "panel", width, height, body);
  layouts.push({ name, panel: `panel_${name}`, regions: options.regions,
    buttonWidth: options.buttonWidth, columns: options.columns ?? 1 });
}

/** A font the client draws text in, for text that should not use the Minecraft font. */
export function typeface(value: Typeface): void {
  typefaces.push(value);
}

/** A piece of the playback overlay, drawn behind the text of the action bar. A finer `scale` (pixels per unit) is for pieces that are shown large. */
export function overlay(name: string, width: number, body: string, scale?: number): void {
  image(name, "overlay", width, OVERLAY_HEIGHT, body, scale);
}

/**
 * A frame of the spinner, shown as the subtitle of a title in the middle of the screen. The body is
 * 18 units high. The pack adds the empty rows below it that its position needs.
 */
export function spinner(name: string, width: number, body: string, scale?: number): void {
  image(name, "spinner", width, SPINNER_HEIGHT, body, scale);
}
