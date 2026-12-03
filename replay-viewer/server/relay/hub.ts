// The relay itself: sessions of one host and any number of browsers, and the
// forwarding between them. It knows no key, reads no content and stores
// nothing; what it forwards is encrypted end to end. How the connections are
// made is the caller's matter, so this part knows no web server.
import { TokenBucket } from "./rate";
import { CLIENT_PREFIX_BYTES, CloseCode, type HostToRelay, type RelayToHost } from "./wire";

/** One side of a connection, as the relay sees it. */
export interface Peer {
  send(data: string | Uint8Array): void;
  close(code: number, reason: string): void;
}

/** What the relay needs from a connection after accepting it. */
export interface Connection {
  receive(data: string | Uint8Array): void;
  /** The connection is gone; may be called more than once. */
  closed(): void;
}

export interface RelayLimits {
  maxSessions: number;
  maxClientBytes: number;
  maxHostBytes: number;
  clientMessagesPerSecond: number;
  clientBurst: number;
}

export const DEFAULT_LIMITS: RelayLimits = {
  maxSessions: 100,
  maxClientBytes: 64 * 1024,
  maxHostBytes: 4 * 1024 * 1024,
  clientMessagesPerSecond: 20,
  clientBurst: 60,
};

interface Session {
  host: Peer;
  clients: Map<number, Peer>;
  lastClient: number;
}

function newSessionId(): string {
  return Buffer.from(crypto.getRandomValues(new Uint8Array(16))).toString("base64url");
}

function tell(host: Peer, message: RelayToHost): void {
  host.send(JSON.stringify(message));
}

function parseControl(text: string): HostToRelay | undefined {
  try {
    const message = JSON.parse(text) as Partial<HostToRelay> | null;
    return message?.type === "disconnect" && Number.isInteger(message.client) ? (message as HostToRelay) : undefined;
  } catch {
    return undefined;
  }
}

export class RelayHub {
  readonly #sessions = new Map<string, Session>();

  constructor(
    private readonly limits: RelayLimits = DEFAULT_LIMITS,
    private readonly now?: () => number,
  ) {}

  get sessions(): number {
    return this.#sessions.size;
  }

  /** Opens a session for an authenticated server. */
  host(peer: Peer): Connection | undefined {
    if (this.#sessions.size >= this.limits.maxSessions) {
      peer.close(CloseCode.limit, "too many sessions");
      return undefined;
    }
    const id = newSessionId();
    const session: Session = { host: peer, clients: new Map(), lastClient: 0 };
    this.#sessions.set(id, session);
    tell(peer, { type: "session", id });

    const end = () => {
      if (this.#sessions.get(id) !== session) return;
      this.#sessions.delete(id);
      for (const client of session.clients.values()) client.close(CloseCode.hostGone, "the server left");
      session.clients.clear();
    };
    const refuse = (code: number, reason: string) => {
      end();
      peer.close(code, reason);
    };
    return {
      receive: (data) => {
        if (this.#sessions.get(id) !== session) return;
        if (typeof data === "string") {
          const control = parseControl(data);
          if (!control) return refuse(CloseCode.unsupported, "unknown control message");
          this.#remove(session, control.client, CloseCode.rejected, "closed by the server");
          return;
        }
        if (data.length < CLIENT_PREFIX_BYTES) return refuse(CloseCode.unsupported, "frame without a client");
        if (data.length > CLIENT_PREFIX_BYTES + this.limits.maxHostBytes) {
          return refuse(CloseCode.tooLarge, "message too large");
        }
        const number = new DataView(data.buffer, data.byteOffset).getUint32(0);
        // The browser may have left while the answer was on its way.
        session.clients.get(number)?.send(data.subarray(CLIENT_PREFIX_BYTES));
      },
      closed: end,
    };
  }

  /** Connects a browser to a session. */
  join(id: string, peer: Peer): Connection | undefined {
    const session = this.#sessions.get(id);
    if (!session) {
      peer.close(CloseCode.unknownSession, "unknown session");
      return undefined;
    }
    const number = ++session.lastClient;
    const rate = new TokenBucket(this.limits.clientMessagesPerSecond, this.limits.clientBurst, this.now);
    session.clients.set(number, peer);
    tell(session.host, { type: "joined", client: number });
    return {
      receive: (data) => {
        if (session.clients.get(number) !== peer) return;
        if (typeof data === "string") {
          return this.#remove(session, number, CloseCode.unsupported, "binary messages only");
        }
        if (data.length > this.limits.maxClientBytes) {
          return this.#remove(session, number, CloseCode.tooLarge, "message too large");
        }
        if (!rate.take()) return this.#remove(session, number, CloseCode.limit, "too many messages");
        const frame = new Uint8Array(CLIENT_PREFIX_BYTES + data.length);
        new DataView(frame.buffer).setUint32(0, number);
        frame.set(data, CLIENT_PREFIX_BYTES);
        session.host.send(frame);
      },
      closed: () => this.#remove(session, number),
    };
  }

  /** Forgets a browser, closes it if a code is given and tells the host. */
  #remove(session: Session, number: number, code?: number, reason = ""): void {
    const client = session.clients.get(number);
    if (!client) return;
    session.clients.delete(number);
    if (code !== undefined) client.close(code, reason);
    tell(session.host, { type: "left", client: number });
  }
}
