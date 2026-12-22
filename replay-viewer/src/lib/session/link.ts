// Session links: <viewer>/inspect#k=<key> and <viewer>/edit#k=<key>, the route
// naming what the session is for. The key is all a link holds, and it is in the
// fragment, which is never sent to a server: where the session is found at the
// relay follows from the key, so nobody reaches a session without its link.
import { JOIN_PATH } from "../../../relay/wire";
import { fromBase64, toBase64Url } from "../bytes";
import { PROTOCOL } from "./channel";

const ADDRESS_BITS = 128;

/** Where the session of a link is found at the relay; the server derives the same. */
export async function sessionAddress(key: string): Promise<string> {
	const master = await crypto.subtle.importKey("raw", fromBase64(key), "HKDF", false, ["deriveBits"]);
	const info = new TextEncoder().encode(`replay-session/${PROTOCOL}|address`);
	const bits = await crypto.subtle.deriveBits(
		{ name: "HKDF", hash: "SHA-256", salt: new Uint8Array(), info },
		master,
		ADDRESS_BITS
	);
	return toBase64Url(new Uint8Array(bits));
}

/** The WebSocket address of the session of a link, on the origin of the viewer page. */
export async function relayUrl(page: string, key: string): Promise<string> {
	const url = new URL(`${JOIN_PATH}${await sessionAddress(key)}`, page);
	url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
	return url.toString();
}
