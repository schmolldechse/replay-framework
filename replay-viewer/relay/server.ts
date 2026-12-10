// The relay as a service of its own: it joins the Minecraft servers that open
// inspection and editor sessions with the browsers that open them. A reverse
// proxy passes /relay/ to it, so browsers reach it on the viewer's origin.
//   RELAY_TOKEN         shared secret of the Minecraft servers (at least 16 characters)
//   RELAY_MAX_SESSIONS  most sessions at once (100)
//   HOST, PORT          where to listen (0.0.0.0 and 8787)
import { createRelay, type RelayOptions, type SocketData } from "./websocket";

export interface RelayServerOptions {
  port: number;
  hostname?: string;
  relay: RelayOptions;
}

export function serve({ port, hostname, relay: options }: RelayServerOptions) {
  const relay = createRelay(options);
  return Bun.serve<SocketData>({
    port,
    hostname,
    fetch(request, server) {
      const routed = relay.route(request, server);
      if (routed) return routed.response;
      if (new URL(request.url).pathname === "/healthz") return new Response("ok", { headers: { "Cache-Control": "no-store" } });
      return new Response("Not found", { status: 404 });
    },
    websocket: relay.websocket,
  });
}

if (import.meta.main) {
  const token = process.env.RELAY_TOKEN?.trim();
  if (!token) {
    console.error("RELAY_TOKEN is not set: the relay needs a shared secret of at least 16 characters.");
    process.exit(1);
  }
  const server = serve({
    port: Number(process.env.PORT ?? 8787),
    hostname: process.env.HOST ?? "0.0.0.0",
    relay: { token, limits: { maxSessions: Number(process.env.RELAY_MAX_SESSIONS ?? 100) } },
  });
  console.log(`replay relay on port ${server.port}`);
}
