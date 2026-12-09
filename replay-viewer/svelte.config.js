import adapter from "@sveltejs/adapter-static";
import { vitePreprocess } from "@sveltejs/vite-plugin-svelte";

export default {
  preprocess: vitePreprocess(),
  kit: {
    // One page that decides by the hash what to show: links in chat are
    // `#/r/…`, `#/i/…` and `#/e/…`, and their key never reaches a server.
    adapter: adapter({ pages: "dist", assets: "dist", fallback: "index.html" }),
    router: { type: "hash" },
  },
};
