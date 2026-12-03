// Binds the relay to Bun's web server: routes, the host's token and the
// WebSocket events.
import type { Server, ServerWebSocket, WebSocketHandler } from "bun";
import { createHash, timingSafeEqual } from "node:crypto";
import { type Connection, DEFAULT_LIMITS, type Peer, RelayHub, type RelayLimits } from "./hub";
import { CLIENT_PREFIX_BYTES, HOST_PATH, JOIN_PATH, SESSION_ID } from "./wire";

const MIN_TOKEN_LENGTH = 16;

export interface RelayOptions {
  /** Shared secret of the servers that may open sessions. */
  token: string;
  limits?: Partial<RelayLimits>;
}

export interface SocketData {
  /** The session a browser joins; absent for a server. */
  join?: string;
  connection?: Connection;
}

export interface Relay {
  /** Handles a request of the relay's routes; `false` for every other path. */
  route(request: Request, server: Server<SocketData>): { response: Response | undefined } | false;
  websocket: WebSocketHandler<SocketData>;
}

function digest(value: string): Buffer {
  return createHash("sha256").update(value).digest();
}

function peer(socket: ServerWebSocket<SocketData>): Peer {
  return {
    send: (data) => void socket.send(data),
    close: (code, reason) => socket.close(code, reason),
  };
}

export function createRelay(options: RelayOptions): Relay {
  if (options.token.length < MIN_TOKEN_LENGTH) {
    throw new Error(`the relay token needs at least ${MIN_TOKEN_LENGTH} characters`);
  }
  const limits = { ...DEFAULT_LIMITS, ...options.limits };
  const hub = new RelayHub(limits);
  const authorization = digest(`Bearer ${options.token}`);

  const upgrade = (request: Request, server: Server<SocketData>, data: SocketData) => ({
    response: server.upgrade(request, { data }) ? undefined : new Response("WebSocket expected", { status: 426 }),
  });

  return {
    route(request, server) {
      const path = new URL(request.url).pathname;
      if (path === HOST_PATH) {
        const given = digest(request.headers.get("Authorization") ?? "");
        if (!timingSafeEqual(given, authorization)) return { response: new Response("Unauthorized", { status: 401 }) };
        return upgrade(request, server, {});
      }
      if (path.startsWith(JOIN_PATH)) {
        const id = path.slice(JOIN_PATH.length);
        if (!SESSION_ID.test(id)) return { response: new Response("Not found", { status: 404 }) };
        // An unknown session is closed after the upgrade: a browser cannot
        // read the status of a refused one.
        return upgrade(request, server, { join: id });
      }
      return false;
    },
    websocket: {
      maxPayloadLength: CLIENT_PREFIX_BYTES + limits.maxHostBytes,
      backpressureLimit: 4 * limits.maxHostBytes,
      closeOnBackpressureLimit: true,
      sendPings: true,
      idleTimeout: 120,
      open(socket) {
        const { join } = socket.data;
        socket.data.connection = join === undefined ? hub.host(peer(socket)) : hub.join(join, peer(socket));
      },
      message(socket, message) {
        socket.data.connection?.receive(message);
      },
      close(socket) {
        socket.data.connection?.closed();
      },
    },
  };
}
