import { defineConfig } from "vite";
import { svelte } from "@sveltejs/vite-plugin-svelte";

export default defineConfig({
  plugins: [svelte()],
  // Relative asset paths: the build runs from any directory or sub-path.
  base: "./",
  build: { target: "es2022" },
});
