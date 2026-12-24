// A relay without the viewer around it, for the tests and for `bun run demo`.
import { withRelay } from "../relay/serve";
import { createRelay, type RelayOptions } from "../relay/websocket";

export function serveRelay(port: number, options: RelayOptions) {
	return Bun.serve(withRelay({ port }, createRelay(options)));
}
