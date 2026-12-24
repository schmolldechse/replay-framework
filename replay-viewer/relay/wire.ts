// What the relay, the browser and the server agree on outside the
// encryption: routes, close codes and the control messages a host gets.

export const HOST_PATH = "/relay/host";
export const JOIN_PATH = "/relay/join/";

/** Where a session is found: 16 bytes as base64url, derived from the key of its link. */
export const SESSION_ID = /^[A-Za-z0-9_-]{22}$/;

/** Host frames start with the browser's number: 4 bytes, big endian. */
export const CLIENT_PREFIX_BYTES = 4;

export const CloseCode = {
	normal: 1000,
	/** The relay stops. */
	goingAway: 1001,
	unsupported: 1003,
	tooLarge: 1009,
	/** The server has not proven that it has the token of the relay. */
	unauthorized: 4401,
	/** There is no such session, or it has ended. */
	unknownSession: 4404,
	/** The server of the session left the relay. */
	hostGone: 4410,
	/** A limit of the relay: too many sessions or messages. */
	limit: 4429,
	/** The server of the session closed this browser's connection. */
	rejected: 4403
} as const;

/** Text frames between relay and host. The relay asks first, and has a session once it has said `opened`. */
export type RelayToHost =
	| { type: "challenge"; nonce: string }
	| { type: "opened" }
	| { type: "joined"; client: number }
	| { type: "left"; client: number };

/** The first message of a host opens its session, with the proof that it has the token. */
export type Opening = { type: "open"; session: string; proof: string };
export type HostToRelay = Opening | { type: "disconnect"; client: number };
