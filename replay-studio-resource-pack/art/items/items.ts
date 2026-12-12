// The textures of the playback items of the hotbar: a flat icon in the accent colour on nothing,
// 128 by 128 pixels, drawn on the 32 unit grid of the first version. The speed items carry their factor under the icon. Replace a texture by a
// better one by changing the icon's SVG file in ../icons/ or by committing a PNG over the result.
import { Resvg } from "@resvg/resvg-js";
import { mkdirSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { icon } from "../kit/icons.ts";
import { palette as c } from "../kit/palette.ts";

const SIZE = 128;
/** Pixels per unit of the 32 unit grid the positions below are given in. */
const U = SIZE / 32;
const font = fileURLToPath(new URL("../fonts/Outfit-Bold.ttf", import.meta.url));
const ALARM = "#ff9a9a";
const EMPTY = "#71717a";

interface Item { name: string; icon: string; color: string; label?: string }

const items: Item[] = [
  { name: "play", icon: "play", color: c.accentHover },
  { name: "pause", icon: "pause", color: c.accentHover },
  { name: "restart", icon: "reset", color: c.accentHover },
  { name: "rewind", icon: "rewind", color: c.accentHover },
  { name: "forward", icon: "forward", color: c.accentHover },
  { name: "speed_0_25", icon: "gauge", color: c.accentHover, label: "0.25x" },
  { name: "speed_0_5", icon: "gauge", color: c.accentHover, label: "0.5x" },
  { name: "speed_1", icon: "gauge", color: c.accentHover, label: "1x" },
  { name: "speed_2", icon: "gauge", color: c.accentHover, label: "2x" },
  { name: "speed_4", icon: "gauge", color: c.accentHover, label: "4x" },
  { name: "leave", icon: "leave", color: ALARM },
  // The empty slots of a recorded player: a quiet picture of what belongs there.
  { name: "empty_helmet", icon: "helmet", color: EMPTY },
  { name: "empty_chestplate", icon: "chestplate", color: EMPTY },
  { name: "empty_leggings", icon: "leggings", color: EMPTY },
  { name: "empty_boots", icon: "boots", color: EMPTY },
  { name: "empty_offhand", icon: "offhand", color: EMPTY },
];

function svg(item: Item): string {
  // Lucide's 24 unit grid scaled by U: the stroke stays 2 units wide, as sharp as the texture is large.
  const body = item.label
    ? icon(item.icon, 5 * U, 1 * U, 22 * U, item.color)
      + `<text x="${16 * U}" y="${30 * U}" font-family="Outfit" font-weight="700" font-size="${9 * U}" text-anchor="middle" `
      + `fill="${item.color}">${item.label}</text>`
    : icon(item.icon, 4 * U, 4 * U, 24 * U, item.color);
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${SIZE}" height="${SIZE}" viewBox="0 0 ${SIZE} ${SIZE}">${body}</svg>`;
}

/** Writes the textures into the folder of the pack's hand-made assets. */
export function renderItems(): number {
  const out = fileURLToPath(new URL("../../src/main/resources/assets/replay_studio/textures/item/", import.meta.url));
  mkdirSync(out, { recursive: true });
  for (const item of items) {
    const png = new Resvg(svg(item), {
      fitTo: { mode: "width", value: SIZE },
      font: { loadSystemFonts: false, fontFiles: [font], defaultFontFamily: "Outfit" },
    }).render().asPng();
    writeFileSync(out + `${item.name}.png`, png);
  }
  return items.length;
}
