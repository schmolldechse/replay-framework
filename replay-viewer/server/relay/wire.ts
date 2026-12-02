// What the relay, the browser and the server agree on outside the
// encryption: routes, close codes and the control messages a host gets.

export const HOST_PATH = "/relay/host";
export const JOIN_PATH = "/relay/join/";

/** A session identifier: 16 random bytes as base64url. */
export const SESSION_ID = /^[A-Za-z0-9_-]{22}$/;

/** Host frames start with the browser's number: 4 bytes, big endian. */
export const CLIENT_PREFIX_BYTES = 4;

export const CloseCode = {
  normal: 1000,
  unsupported: 1003,
  tooLarge: 1009,
  /** There is no such session, or it has ended. */
  unknownSession: 4404,
  /** The server of the session left the relay. */
  hostGone: 4410,
  /** A limit of the relay: too many sessions or messages. */
  limit: 4429,
  /** The server of the session closed this browser's connection. */
  rejected: 4403,
} as const;

/** Text frames between relay and host. */
export type RelayToHost =
  | { type: "session"; id: string }
  | { type: "joined"; client: number }
  | { type: "left"; client: number };

export type HostToRelay = { type: "disconnect"; client: number };
