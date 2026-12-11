// Session links: <viewer>/inspect/<session>#k=<key> and <viewer>/edit/<session>#k=<key>,
// the route naming what the session is for. The fragment is never sent to a
// server, and the relay is the viewer's own origin, never part of the link.
import { JOIN_PATH } from "../../../relay/wire";

export interface SessionLink {
	session: string;
	key: string;
}

/** The WebSocket address of a session, on the origin of the viewer page. */
export function relayUrl(page: string, session: string): string {
	const url = new URL(`${JOIN_PATH}${session}`, page);
	url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
	return url.toString();
}
