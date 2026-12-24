import adapter from "@sveltejs/adapter-bun";
import { sveltekit } from "@sveltejs/kit/vite";
import tailwindcss from "@tailwindcss/vite";
import { defineConfig } from "vite";

export default defineConfig({
	// The relay of `bun run demo`, or of the one named in RELAY_URL. Only its sessions go
	// there: the pages import from relay/ too, and this server has to answer those requests.
	server: { proxy: { "/relay/join/": { target: process.env.RELAY_URL ?? "http://127.0.0.1:8787", ws: true } } },
	// No file is inlined as a data: address, which the content security policy would refuse.
	build: { assetsInlineLimit: 0 },
	plugins: [
		tailwindcss(),
		sveltekit({
			// Assets are compressed once, here: no proxy is needed in front that would do it.
			adapter: adapter({ precompress: true }),
			// Experimental in Svelte and SvelteKit: `await` in components and remote functions.
			compilerOptions: { experimental: { async: true } },
			experimental: { remoteFunctions: true },
			// Scripts and styles of the app itself, nothing from elsewhere. The
			// browser talks only to its own origin: reports come through a remote
			// function, so the address of the store never reaches it, and the relay
			// is part of the same server, on /relay.
			csp: {
				mode: "auto",
				directives: {
					"default-src": ["self"],
					"script-src": ["self"],
					"style-src": ["self", "unsafe-inline"],
					"img-src": ["self", "data:"],
					"connect-src": ["self"],
					"object-src": ["none"],
					"base-uri": ["none"],
					"frame-ancestors": ["none"]
				}
			}
		})
	]
});
