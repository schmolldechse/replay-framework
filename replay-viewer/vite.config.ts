import { defineConfig } from "vite";
import { svelte } from "@sveltejs/vite-plugin-svelte";

export default defineConfig({
  plugins: [svelte()],
  // Relative asset paths: the build runs from any directory or sub-path.
  base: "./",
  build: { target: "es2022" },
  // The relay of `bun run demo`, or of a viewer server named in RELAY_URL.
  server: { proxy: { "/relay": { target: process.env.RELAY_URL ?? "http://127.0.0.1:8787", ws: true } } },
});
