// The pieces of the playback overlay: a dark band, the icons of the states, and a track with its
// fill. The plugin puts them together under the text of the action bar. All are 18 units high, the
// height of the band: the text sits in the upper half, the track below it.
import { icon } from "../kit/icons.ts";
import { palette as c } from "../kit/palette.ts";
import { overlay, spinner } from "../kit/pack.ts";

/** Pieces of 1, 2, 4 ... 2^(BITS - 1) units build any width up to 2^BITS - 1. Matches Layouts.BAR_BITS. */
const BITS = 9;
/** How dark the band is. 62 % keeps white text above 4.5 : 1 on snow, the brightest ground. */
const BAND = ".62";
const RADIUS = 4;
const TRACK = { top: 13, height: 3 };

// the band: two ends and fills of 2^k units between them, named like the bars of the dialogs
overlay("ovbl", RADIUS, `<path d="M${RADIUS} 0V18A${RADIUS} ${RADIUS} 0 0 1 0 14V4A${RADIUS} ${RADIUS} 0 0 1 ${RADIUS} 0Z" `
  + `fill="#000" fill-opacity="${BAND}"/>`);
overlay("ovbr", RADIUS, `<path d="M0 0A${RADIUS} ${RADIUS} 0 0 1 ${RADIUS} 4V14A${RADIUS} ${RADIUS} 0 0 1 0 18Z" `
  + `fill="#000" fill-opacity="${BAND}"/>`);
for (let bit = 0; bit < BITS; bit++) {
  overlay(`ovbm${bit}`, 1 << bit, `<rect width="${1 << bit}" height="18" fill="#000" fill-opacity="${BAND}"/>`);
}

// the track and the part of it that has been played
for (let bit = 0; bit < BITS; bit++) {
  const w = 1 << bit;
  overlay(`ovtm${bit}`, w, `<rect y="${TRACK.top}" width="${w}" height="${TRACK.height}" fill="#3b3b42"/>`);
  overlay(`ovfm${bit}`, w, `<rect y="${TRACK.top}" width="${w}" height="${TRACK.height}" fill="${c.accent}"/>`);
}

// A marker on the track: a dot on the track's line with a dark ring. The dot is white, so that the
// plugin can colour it with the text colour; the ring is black and stays dark. A faint square keeps
// the outer pixel columns from being fully transparent, which the client's font rendering does not allow.
overlay("ovk", 5, `<rect y="12" width="5" height="5" fill="#000" fill-opacity=".02"/>`
  + `<circle cx="2.5" cy="14.5" r="2.5" fill="#000" fill-opacity=".8"/><circle cx="2.5" cy="14.5" r="1.7" fill="#fff"/>`);

// The icons are 10 units, centred on the text. A faint square keeps the last pixel column from
// being fully transparent, which the client's font rendering does not allow.
const SIZE = 10;
const states: [string, string, string][] = [
  ["pause", "pause", c.accent],
  ["play", "play", c.accent],
  ["ended", "status", c.accent],
  ["buffer", "warn", c.warn],
  ["failed", "failed", c.badText],
];
for (const [name, glyph, color] of states) {
  overlay(`ovi_${name}`, SIZE, `<rect width="${SIZE}" height="18" fill="#000" fill-opacity=".02"/>`
    + icon(glyph, 0, 1.5, SIZE, color));
}

// The spinner is shown at twice the size of a unit, so it is drawn at 8 pixels per unit: one pixel
// of the file is a quarter of a screen pixel at GUI scale 2.
const SPINNER_SCALE = 8;

// The spinner of a replay that loads: a ring of which an arc turns. Twelve frames of 30 degrees, shown
// in turn as the subtitle, on a dark disc like the band so that it reads on any ground.
const FRAMES = 12;
for (let frame = 0; frame < FRAMES; frame++) {
  spinner(`ovs${frame}`, 18,
    `<circle cx="9" cy="9" r="9" fill="#000" fill-opacity="${BAND}"/>`
    + `<circle cx="9" cy="9" r="5.5" fill="none" stroke="${c.accent}" stroke-opacity=".25" stroke-width="2"/>`
    + `<circle cx="9" cy="9" r="5.5" fill="none" stroke="${c.accent}" stroke-width="2" stroke-linecap="round" `
    + `stroke-dasharray="14 20.6" transform="rotate(${frame * 360 / FRAMES} 9 9)"/>`, SPINNER_SCALE);
}
