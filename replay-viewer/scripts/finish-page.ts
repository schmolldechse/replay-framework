// Makes the fallback page of SvelteKit fit how the viewer is served. Run after
// the build.
//
// 1. The page names its files from the root (`/_app/…`), which breaks a viewer
//    served below a path. The hash router keeps the page at the root of
//    whatever it is served from, so the files can be named relative to it.
// 2. The page starts the app with an inline script. The server of the
//    container allows no inline scripts, so the script moves to a file of its
//    own. The file sits next to the page, because the paths it imports are
//    relative to it, and the script stays in the same place in the page,
//    because it finds its element by its position.
import { createHash } from "node:crypto";
import { join } from "node:path";

const dist = join(import.meta.dir, "..", "dist");
const page = join(dist, "index.html");
let html = (await Bun.file(page).text()).replaceAll('"/_app/', '"./_app/');

const inline = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)];
if (inline.length !== 1) throw new Error(`expected one inline script in dist/index.html, found ${inline.length}`);
const code = inline[0]![1]!;
const name = `boot.${createHash("sha256").update(code).digest("hex").slice(0, 8)}.js`;
await Bun.write(join(dist, name), code);
html = html.replace(inline[0]![0], `<script src="./${name}"></script>`);

if (/["'(]\/_app\//.test(html) || /<script>/.test(html)) throw new Error("dist/index.html was not rewritten completely");
await Bun.write(page, html);
