// Puts the relay into a server that already answers requests: the relay takes
// its own routes and the WebSockets, and leaves every other request alone.
import type { Server } from "bun";
import type { Relay, SocketData } from "./websocket";

/** What a server without WebSockets starts with: any option of `Bun.serve`, and how it answers. */
export interface App {
	fetch?(request: Request, server: Server<SocketData>): Response | undefined | Promise<Response | undefined>;
	[option: string]: unknown;
}

export function withRelay(app: App, relay: Relay): Bun.Serve.Options<SocketData> {
	return {
		...app,
		websocket: relay.websocket,
		fetch(request: Request, server: Server<SocketData>) {
			const routed = relay.route(request, server);
			if (routed) return routed.response;
			return app.fetch ? app.fetch(request, server) : new Response("Not found", { status: 404 });
		}
	} as Bun.Serve.Options<SocketData>;
}
