// The production server: the built app and, with a RELAY_TOKEN, the relay in
// the same process. The official Bun adapter calls Bun.serve itself and takes
// no WebSocket handler, so its one call is given the relay on the way.
//   RELAY_TOKEN         shared secret of the Minecraft servers (at least 16 characters);
//                       without it there is no relay, and everything else works
//   RELAY_MAX_SESSIONS  most sessions at once (100)
import { type App, withRelay } from "./relay/serve";
import { createRelay } from "./relay/websocket";

function maxSessions(value = "100"): number {
	const sessions = Number(value);
	if (!Number.isInteger(sessions) || sessions < 1) throw new Error("RELAY_MAX_SESSIONS must be a whole number of at least 1");
	return sessions;
}

const app = () => import("./build/index.js" as string);
const token = process.env.RELAY_TOKEN?.trim();

if (!token) {
	await app();
} else {
	const relay = createRelay({ token, limits: { maxSessions: maxSessions(process.env.RELAY_MAX_SESSIONS) } });
	// Heard before the adapter's own handler, which waits for connections that are open.
	for (const signal of ["SIGTERM", "SIGINT"] as const) process.once(signal, () => relay.close());

	const serve = Bun.serve;
	let served = false;
	Bun.serve = ((options: App) => {
		served = true;
		return serve(withRelay(options, relay));
	}) as typeof Bun.serve;
	await app();
	Bun.serve = serve;
	// An adapter that starts its server in another way would leave the relay out without a word.
	if (!served) throw new Error("the built app did not start through Bun.serve, so it has no relay");
}
