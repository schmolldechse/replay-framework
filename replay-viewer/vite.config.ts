import { sveltekit } from "@sveltejs/kit/vite";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [sveltekit()],
  build: { target: "es2022" },
  // The relay of `bun run demo`, or of a viewer server named in RELAY_URL.
  server: { proxy: { "/relay": { target: process.env.RELAY_URL ?? "http://127.0.0.1:8787", ws: true } } },
});
