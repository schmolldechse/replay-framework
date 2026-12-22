// Binds the relay to Bun's web server: routes, the introduction of the hosts
// and the WebSocket events.
import type { Server, ServerWebSocket, WebSocketHandler } from "bun";
import { type Connection, DEFAULT_LIMITS, type Peer, RelayHub, type RelayLimits } from "./hub";
import { newNonce, proves } from "./proof";
import { CLIENT_PREFIX_BYTES, CloseCode, HOST_PATH, JOIN_PATH, type Opening, type RelayToHost, SESSION_ID } from "./wire";

const MIN_TOKEN_LENGTH = 16;
/** An opening is a session and a proof, nothing longer. */
const MAX_OPENING_LENGTH = 512;
const INTRODUCTION_MS = 10_000;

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
	/** Lets go of every host, and with it of the browsers, so that a server that stops need not wait for them. */
	close(): void;
}

function peer(socket: ServerWebSocket<SocketData>): Peer {
	return {
		send: (data) => void socket.send(data),
		close: (code, reason) => socket.close(code, reason)
	};
}

function parseOpening(data: string | Uint8Array): Opening | undefined {
	if (typeof data !== "string" || data.length > MAX_OPENING_LENGTH) return undefined;
	try {
		const message = JSON.parse(data) as Partial<Opening> | null;
		return message?.type === "open" && SESSION_ID.test(String(message.session)) && typeof message.proof === "string"
			? (message as Opening)
			: undefined;
	} catch {
		return undefined;
	}
}

/** Asks a host for its proof, and only then opens its session. */
function introduce(socket: ServerWebSocket<SocketData>, hub: RelayHub, token: string): Connection {
	const nonce = newNonce();
	const refuse = () => {
		socket.data.connection = undefined;
		socket.close(CloseCode.unauthorized, "a proof of the token is needed");
	};
	const late = setTimeout(refuse, INTRODUCTION_MS);
	socket.send(JSON.stringify({ type: "challenge", nonce } satisfies RelayToHost));
	return {
		receive(data) {
			clearTimeout(late);
			const opening = parseOpening(data);
			if (!opening || !proves(token, nonce, opening.session, opening.proof)) return refuse();
			socket.data.connection = hub.host(opening.session, peer(socket));
		},
		closed: () => clearTimeout(late)
	};
}

export function createRelay(options: RelayOptions): Relay {
	if (options.token.length < MIN_TOKEN_LENGTH) {
		throw new Error(`the relay token needs at least ${MIN_TOKEN_LENGTH} characters`);
	}
	const limits = { ...DEFAULT_LIMITS, ...options.limits };
	const hub = new RelayHub(limits);
	const hosts = new Set<ServerWebSocket<SocketData>>();

	const upgrade = (request: Request, server: Server<SocketData>, data: SocketData) => ({
		response: server.upgrade(request, { data }) ? undefined : new Response("WebSocket expected", { status: 426 })
	});

	return {
		route(request, server) {
			const path = new URL(request.url).pathname;
			if (path === HOST_PATH) return upgrade(request, server, {});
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
				if (join === undefined) hosts.add(socket);
				socket.data.connection = join === undefined ? introduce(socket, hub, options.token) : hub.join(join, peer(socket));
			},
			message(socket, message) {
				socket.data.connection?.receive(message);
			},
			close(socket) {
				hosts.delete(socket);
				socket.data.connection?.closed();
			}
		},
		close() {
			for (const host of hosts) host.close(CloseCode.goingAway, "the relay stops");
		}
	};
}
