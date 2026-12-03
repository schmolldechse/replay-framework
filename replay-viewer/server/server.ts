// Serves the built viewer, its configuration and the relay of the packet
// inspector. Used by the container image; any web server can serve dist/ and
// a viewer-config.json, but only this one relays.
//   BYTEBIN_URL         address of the bytebin store as browsers reach it
//   RELAY_TOKEN         shared secret of the Minecraft servers; without it
//                       the relay is off
//   RELAY_MAX_SESSIONS  most inspection sessions at once (100)
//   PORT                port to listen on (8080)
//   DIST                directory of the built viewer (dist/ next to this file's parent)
import { join, normalize, sep } from "node:path";
import { createRelay, type RelayOptions, type SocketData } from "./relay/websocket";

export interface ServerOptions {
  dist: string;
  bytebinUrl?: string;
}

export interface ViewerOptions extends ServerOptions {
  port: number;
  relay?: RelayOptions;
}

function securityHeaders(options: ServerOptions): Record<string, string> {
  const store = options.bytebinUrl ? ` ${new URL(options.bytebinUrl).origin}` : "";
  return {
    "Content-Security-Policy":
      `default-src 'self'; connect-src 'self'${store}; style-src 'self' 'unsafe-inline'; img-src 'self' data:; ` +
      "object-src 'none'; base-uri 'none'; frame-ancestors 'none'",
    "Referrer-Policy": "no-referrer",
    "X-Content-Type-Options": "nosniff",
  };
}

export function createHandler(options: ServerOptions): (request: Request) => Promise<Response> {
  const root = normalize(options.dist);
  const headers = securityHeaders(options);
  return async (request) => {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed", { status: 405, headers });
    }
    let path: string;
    try {
      path = decodeURIComponent(new URL(request.url).pathname);
    } catch {
      return new Response("Bad request", { status: 400, headers });
    }
    if (path === "/viewer-config.json") {
      return Response.json(options.bytebinUrl ? { bytebinUrl: options.bytebinUrl } : {},
        { headers: { ...headers, "Cache-Control": "no-store" } });
    }
    const target = normalize(join(root, path.endsWith("/") ? `${path}index.html` : path));
    if (target !== root && !target.startsWith(root.endsWith(sep) ? root : root + sep)) {
      return new Response("Not found", { status: 404, headers });
    }
    const file = Bun.file(target);
    if (!(await file.exists())) return new Response("Not found", { status: 404, headers });
    // Asset names carry a hash of their content; the page itself must be revalidated.
    const cache = path.startsWith("/assets/") ? "public, max-age=31536000, immutable" : "no-cache";
    return new Response(file, { headers: { ...headers, "Cache-Control": cache } });
  };
}

/** Starts the web server of the container. */
export function serve(options: ViewerOptions) {
  const page = createHandler(options);
  const relay = options.relay && createRelay(options.relay);
  if (!relay) return Bun.serve({ port: options.port, fetch: page });
  return Bun.serve<SocketData>({
    port: options.port,
    fetch(request, server) {
      const routed = relay.route(request, server);
      return routed ? routed.response : page(request);
    },
    websocket: relay.websocket,
  });
}

if (import.meta.main) {
  const bytebinUrl = process.env.BYTEBIN_URL?.trim() || undefined;
  const token = process.env.RELAY_TOKEN?.trim() || undefined;
  const maxSessions = Number(process.env.RELAY_MAX_SESSIONS || 100);
  const server = serve({
    port: Number(process.env.PORT ?? 8080),
    dist: process.env.DIST ?? join(import.meta.dir, "..", "dist"),
    bytebinUrl,
    relay: token ? { token, limits: { maxSessions } } : undefined,
  });
  console.log(`replay viewer on port ${server.port}, store ${bytebinUrl ?? "not configured"}, ` +
    `relay ${token ? "on" : "off"}`);
}
