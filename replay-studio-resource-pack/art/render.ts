// Renders every graphic of the pack and writes ../generated/: the PNG files and pack.json, which
// the Gradle task generateGuiAssets turns into the pack's fonts. Run `bun run render` after a
// change and commit ../generated/; the Gradle build itself needs no Bun. resvg draws the same
// pixels on Windows, Linux and macOS, without a browser or system fonts.
import { Resvg } from "@resvg/resvg-js";
import { mkdirSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { relative } from "node:path";
import { fileURLToPath } from "node:url";
import { images, layouts, NAMESPACE, SCALE, typefaces } from "./kit/pack.ts";
import "./dialog/panels.ts";
import "./dialog/sprites.ts";
import "./dialog/buttons.ts";
import "./dialog/typefaces.ts";
import "./overlay/pieces.ts";
import { renderItems } from "./items/items.ts";

const out = fileURLToPath(new URL("../generated/", import.meta.url));
const art = fileURLToPath(new URL("./", import.meta.url));
mkdirSync(out, { recursive: true });

// the plugin looks a button label up by its style and the width its layout gives the buttons
const known = new Set(images.map(image => image.name));
for (const layout of layouts) {
  for (const style of ["plain", "primary", "danger"]) {
    if (!known.has(`btn_${style}_${layout.buttonWidth}`)) {
      throw new Error(`Layout ${layout.name} has buttons ${layout.buttonWidth} wide: add that width to dialog/buttons.ts`);
    }
  }
}

for (const image of images) {
  const png = new Resvg(image.svg, {
    fitTo: { mode: "width", value: image.width * (image.scale ?? SCALE) },
    font: { loadSystemFonts: false },
  }).render().asPng();
  writeFileSync(out + `${image.name}.png`, png);
}
// Images that are no longer declared would linger in the pack.
const wanted = new Set(images.map(image => `${image.name}.png`));
for (const file of readdirSync(out)) {
  if (file.endsWith(".png") && !wanted.has(file)) rmSync(out + file);
}

const manifest = {
  namespace: NAMESPACE,
  scale: SCALE,
  images: images.map(({ name, kind, width, height, scale }) => ({ name, kind, width, height, ...(scale ? { scale } : {}) })),
  layouts: layouts.map(layout => ({
    ...layout,
    regions: Object.entries(layout.regions).map(([name, region]) => ({ name, ...region })),
  })),
  // Paths relative to pack.json.
  typefaces: typefaces.map(face => ({
    ...face,
    file: relative(out, art + face.file).replaceAll("\\", "/"),
    license: relative(out, art + face.license).replaceAll("\\", "/"),
  })),
};
writeFileSync(out + "pack.json", JSON.stringify(manifest, null, 2) + "\n");
console.log(`${images.length} images, ${layouts.length} layouts, ${typefaces.length} typefaces, ${renderItems()} item textures`);
