// Session links: <viewer>/#/<route>/<session>?k=<key>, the route naming what
// the session is for. The fragment is never sent to a server. The relay is the
// viewer's own server, never part of the link.
import { JOIN_PATH } from "../../../server/relay/wire";

export interface SessionLink {
  session: string;
  key: string;
}

export function parseSessionLink(route: string, hash: string): SessionLink | undefined {
  const match = /^#\/([a-z])\/([A-Za-z0-9_-]{22})\?k=([A-Za-z0-9_-]{43})$/.exec(hash);
  return match && match[1] === route ? { session: match[2]!, key: match[3]! } : undefined;
}

/** The WebSocket address of a session, below the address of the viewer page. */
export function relayUrl(page: string, session: string): string {
  const url = new URL(`.${JOIN_PATH}${session}`, page);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  return url.toString();
}
