// Renders the images of the GUI from src/design.ts into the PNG files next to layout.properties.
// Run `bun run render` after changing the design; the PNG files are committed, so the Gradle
// build needs no Node or Bun. resvg draws the same pixels on every operating system.
import { Resvg } from "@resvg/resvg-js";
import { mkdirSync, writeFileSync } from "node:fs";
import { assets } from "./src/design.ts";

/** Pixels per unit; keep it equal to `scale` in layout.properties. */
const PIXELS = 2;
const only = process.argv.slice(2);

for (const [name, asset] of Object.entries(assets)) {
  if (only.length && !only.includes(name)) continue;
  const png = new Resvg(asset.svg, {
    fitTo: { mode: "width", value: asset.width * PIXELS },
    font: { loadSystemFonts: false },
  }).render().asPng();
  writeFileSync(new URL(`./${name}.png`, import.meta.url), png);
  console.log(`${name} ${asset.width * PIXELS}x${asset.height * PIXELS}`);
}
