// `bun run demo`: a relay with a simulated server behind it, to try the
// inspector page without Minecraft. With `bun run dev` running, open the
// printed development link; after `bun run build` the other one works too.
import { join } from "node:path";
import { serve } from "../server/server";
import { INSPECTOR } from "../src/lib/inspect/client";
import { answer } from "./sample-inspection";
import { simulateServer } from "./simulated-server";

const port = Number(process.env.PORT ?? 8787);
const token = "token-of-the-local-demo";
const key = Buffer.from(crypto.getRandomValues(new Uint8Array(32))).toString("base64url");
const relay = serve({ port, dist: join(import.meta.dir, "..", "dist"), relay: { token } });
const server = await simulateServer({ relay: `ws://127.0.0.1:${relay.port}`, token, key, purpose: INSPECTOR.purpose, answer });
const fragment = `#/i/${server.session}?k=${key}`;
console.log(`development: http://localhost:5180/${fragment}`);
console.log(`built:       http://localhost:${relay.port}/${fragment}`);
