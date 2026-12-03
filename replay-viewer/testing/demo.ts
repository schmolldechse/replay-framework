// `bun run demo`: a relay with simulated servers behind it, to try the
// inspector and the editor page without Minecraft. With `bun run dev` running,
// open a printed development link; after `bun run build` the others work too.
//
// The editor's changes are confirmed after a few seconds, as the person would
// in game. DEMO_CONFIRM sets the seconds; with 0 type `confirm`, `discard` or
// `conflict` (someone else writes first) instead.
import { join } from "node:path";
import { serve } from "../server/server";
import { EDITOR } from "../src/lib/edit/client";
import type { EditorRequest } from "../src/lib/generated/editor";
import { INSPECTOR } from "../src/lib/inspect/client";
import { sampleEditor } from "./sample-editor";
import { answer } from "./sample-inspection";
import { simulateServer } from "./simulated-server";

const port = Number(process.env.PORT ?? 8787);
const confirmAfter = Number(process.env.DEMO_CONFIRM ?? 8);
const token = "token-of-the-local-demo";
const newKey = () => Buffer.from(crypto.getRandomValues(new Uint8Array(32))).toString("base64url");
const relay = serve({ port, dist: join(import.meta.dir, "..", "dist"), relay: { token } });
const address = `ws://127.0.0.1:${relay.port}`;
type Answer<Request, Response> = (request: Request) => Response | Promise<Response> | undefined;

const editor = sampleEditor();
let timer: ReturnType<typeof setTimeout> | undefined;
function answerEditor(request: EditorRequest) {
  const response = editor.answer(request);
  if (!(response instanceof Promise) && response.type === "proposal") {
    console.log(`proposed:    ${response.proposal.code}`);
    clearTimeout(timer);
    if (confirmAfter > 0) timer = setTimeout(editor.confirm, confirmAfter * 1000);
  }
  return response;
}

/** Puts one simulated server behind the relay and prints the links to its page. */
async function offer<Request, Response>(route: string, name: string, purpose: string, reply: Answer<Request, Response>) {
  const key = newKey();
  const server = await simulateServer({ relay: address, token, key, purpose, answer: reply });
  const fragment = `#/${route}/${server.session}?k=${key}`;
  console.log(`${name}, development: http://localhost:5180/${fragment}`);
  console.log(`${name}, built:       http://localhost:${relay.port}/${fragment}`);
}

await offer("i", "inspector", INSPECTOR.purpose, answer);
await offer("e", "editor", EDITOR.purpose, answerEditor);

for await (const line of console) {
  const command = line.trim();
  if (command === "confirm") editor.confirm();
  else if (command === "discard") editor.discard();
  else if (command === "conflict") {
    editor.interfere();
    editor.confirm();
  }
}
