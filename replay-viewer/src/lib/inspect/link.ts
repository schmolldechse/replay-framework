// Inspector links: <viewer>/#/i/<session>?k=<key>. The fragment is never sent
// to a server. The relay is the viewer's own server, never part of the link.
import { JOIN_PATH } from "../../../server/relay/wire";

export interface InspectorLink {
  session: string;
  key: string;
}

export function parseInspectorLink(hash: string): InspectorLink | undefined {
  const match = /^#\/i\/([A-Za-z0-9_-]{22})\?k=([A-Za-z0-9_-]{43})$/.exec(hash);
  return match ? { session: match[1]!, key: match[2]! } : undefined;
}

/** The WebSocket address of a session, below the address of the viewer page. */
export function relayUrl(page: string, session: string): string {
  const url = new URL(`.${JOIN_PATH}${session}`, page);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  return url.toString();
}
