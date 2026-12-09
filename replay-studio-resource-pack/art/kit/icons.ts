// The icons of the pack: one SVG file each in ../icons/, from Lucide (ISC license), on a 24 unit
// grid. A file names the icon, so `icon("search", ...)` draws icons/search.svg.
import { readdirSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const folder = fileURLToPath(new URL("../icons/", import.meta.url));
const inner = /<svg[^>]*>([\s\S]*)<\/svg>/;

const paths = new Map<string, string>();
for (const file of readdirSync(folder).filter(name => name.endsWith(".svg"))) {
  const match = inner.exec(readFileSync(folder + file, "utf8"));
  if (!match) throw new Error(`icons/${file} is not an SVG file`);
  paths.set(file.slice(0, -".svg".length), match[1].trim());
}

export type Icon = string;

/** An icon of `size` units with its top left corner at x, y. */
export function icon(name: Icon, x: number, y: number, size: number, color: string): string {
  const path = paths.get(name);
  if (path === undefined) throw new Error(`No icon ${name}: add icons/${name}.svg`);
  return `<g transform="translate(${x} ${y}) scale(${size / 24})" fill="none" stroke="${color}" color="${color}" `
    + `stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${path}</g>`;
}
