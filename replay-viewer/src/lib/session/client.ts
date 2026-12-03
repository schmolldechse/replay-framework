// A browser's connection to one session: handshake, requests with their
// answers, and why it ended. What is asked is the protocol's business.
import { CloseCode } from "../../../server/relay/wire";
import { fromBase64 } from "../bytes";
import { problem } from "../validate";
import { ChannelError, FrameType, readSalt, SALT_BYTES, saltFrame, SecureChannel } from "./channel";
import type { SessionLink } from "./link";

/** Why a connection ended: said by the server, or seen on the connection. */
export type SessionEnd =
  | "STOPPED"
  | "NO_BROWSER"
  | "BROWSERS_GONE"
  | "IDLE"
  | "RELAY_LOST"
  | "SHUTDOWN"
  | "CLOSED"
  | "UNKNOWN_SESSION"
  | "SERVER_GONE"
  | "REJECTED"
  | "LIMIT"
  | "CONNECTION_LOST"
  | "PROTOCOL";

const TEXTS: Record<SessionEnd, (noun: string) => string> = {
  STOPPED: (noun) => `The ${noun} was stopped on the server.`,
  NO_BROWSER: (noun) => `The ${noun} ended because no browser connected in time.`,
  BROWSERS_GONE: (noun) => `The ${noun} ended after the last browser had left.`,
  IDLE: (noun) => `The ${noun} ended because nothing was asked for a while.`,
  RELAY_LOST: () => "The server lost its connection to the relay.",
  SHUTDOWN: () => "The server is shutting down.",
  CLOSED: () => "The connection was closed.",
  UNKNOWN_SESSION: (noun) => `There is no such ${noun}. It has ended, or the link is incomplete.`,
  SERVER_GONE: () => "The server left the relay.",
  REJECTED: () => "The server refused the connection. Copy the whole link again.",
  LIMIT: () => "The relay closed the connection because of too many requests.",
  CONNECTION_LOST: () => "The connection to the relay was lost.",
  PROTOCOL: () => "The server and this viewer do not understand each other.",
};

export function describeEnd(end: SessionEnd, noun = "session"): string {
  return TEXTS[end](noun);
}

/** What one kind of session speaks. */
export interface Protocol {
  /** Enters the derivation of the keys; the server's protocol names the same. */
  purpose: string;
  /** What the person calls such a session. */
  noun: string;
  /** Checks every message of the server. */
  responses: Parameters<typeof problem>[0];
}

export class SessionError extends Error {
  constructor(
    message: string,
    /** Set when the connection has ended. */
    readonly end?: SessionEnd,
  ) {
    super(message);
  }
}

/** The part of a WebSocket the client uses. */
export interface Socket {
  binaryType: BinaryType;
  onopen: (() => void) | null;
  onmessage: ((event: { data: unknown }) => void) | null;
  onclose: ((event: { code: number }) => void) | null;
  send(data: Uint8Array<ArrayBuffer>): void;
  close(): void;
}

export interface ConnectOptions {
  url: string;
  socket?: (url: string) => Socket;
}

/** An answer of any protocol. */
export interface Answer {
  type: string;
  request: number;
}

type Message =
  | { type: "ended"; reason: SessionEnd }
  | { type: "error"; request: number; message: string }
  | Answer;

interface Waiting {
  type: string;
  resolve(answer: Answer): void;
  reject(error: SessionError): void;
}

const ENDS_BY_CODE: Record<number, SessionEnd> = {
  [CloseCode.unknownSession]: "UNKNOWN_SESSION",
  [CloseCode.hostGone]: "SERVER_GONE",
  [CloseCode.rejected]: "REJECTED",
  [CloseCode.limit]: "LIMIT",
};

export class SessionClient {
  /** Settles once, when the connection has ended for whatever reason. */
  readonly ended: Promise<SessionEnd>;
  readonly #waiting = new Map<number, Waiting>();
  #resolveEnded!: (end: SessionEnd) => void;
  #end?: SessionEnd;
  #channel?: SecureChannel;
  #lastRequest = 0;
  // Sealing and opening are asynchronous but must keep the order of messages.
  #outgoing: Promise<void> = Promise.resolve();
  #incoming: Promise<void> = Promise.resolve();

  private constructor(
    private readonly socket: Socket,
    private readonly protocol: Protocol,
  ) {
    this.ended = new Promise((resolve) => (this.#resolveEnded = resolve));
  }

  static async connect(link: SessionLink, protocol: Protocol, options: ConnectOptions): Promise<SessionClient> {
    if (!globalThis.crypto?.subtle) {
      throw new SessionError("The browser can only decrypt on https or localhost. Open the viewer there.", "PROTOCOL");
    }
    const socket = (options.socket ?? ((url) => new WebSocket(url) as unknown as Socket))(options.url);
    const client = new SessionClient(socket, protocol);
    const browserSalt = crypto.getRandomValues(new Uint8Array(SALT_BYTES));
    let welcomed: () => void;
    const welcome = new Promise<void>((resolve) => (welcomed = resolve));

    socket.binaryType = "arraybuffer";
    socket.onopen = () => socket.send(saltFrame(FrameType.hello, browserSalt));
    socket.onclose = ({ code }) => {
      // Messages that arrived before the close are still to be read.
      void client.#incoming.then(() => client.#finish(ENDS_BY_CODE[code] ?? "CONNECTION_LOST"));
    };
    socket.onmessage = ({ data }) => {
      client.#incoming = client.#incoming
        .then(async () => {
          if (client.#end) return;
          if (!(data instanceof ArrayBuffer)) throw new ChannelError("The server sent text.");
          const frame = new Uint8Array(data);
          if (client.#channel) return client.#accept(await client.#channel.open(frame));
          client.#channel = await SecureChannel.create(
            {
              purpose: protocol.purpose,
              key: fromBase64(link.key),
              session: link.session,
              browserSalt,
              serverSalt: readSalt(frame, FrameType.welcome),
            },
            "browser",
          );
          welcomed();
        })
        .catch((error: unknown) => client.#finish("PROTOCOL", error instanceof Error ? error.message : undefined));
    };

    const failed = client.ended.then((end) => {
      throw new SessionError(describeEnd(end, protocol.noun), end);
    });
    await Promise.race([welcome, failed]);
    return client;
  }

  close(): void {
    this.#finish("CLOSED");
  }

  /** Asks a question; the answer has to be of the expected type. */
  ask<T extends Answer>(body: { type: string }, type: T["type"]): Promise<T> {
    if (this.#end) return Promise.reject(new SessionError(this.#describe(this.#end), this.#end));
    const request = ++this.#lastRequest;
    const answer = new Promise<Answer>((resolve, reject) => this.#waiting.set(request, { type, resolve, reject }));
    this.#outgoing = this.#outgoing
      .then(async () => {
        const frame = await this.#channel!.seal(JSON.stringify({ ...body, request }));
        if (!this.#end) this.socket.send(frame);
      })
      .catch(() => this.#finish("CONNECTION_LOST"));
    return answer as Promise<T>;
  }

  #accept(text: string): void {
    const document: unknown = JSON.parse(text);
    const wrong = problem(this.protocol.responses, document);
    if (wrong) throw new ChannelError(`The server sent a message this viewer does not know. ${wrong}`);
    const message = document as Message;
    if (message.type === "ended" && "reason" in message) return this.#finish(message.reason);
    const { request } = message as Answer;
    const waiting = this.#waiting.get(request);
    if (!waiting) return;
    this.#waiting.delete(request);
    if (message.type === "error" && "message" in message) waiting.reject(new SessionError(message.message));
    else if (message.type === waiting.type) waiting.resolve(message as Answer);
    else throw new ChannelError("The server answered another question.");
  }

  #describe(end: SessionEnd): string {
    return describeEnd(end, this.protocol.noun);
  }

  #finish(end: SessionEnd, detail?: string): void {
    if (this.#end) return;
    this.#end = end;
    for (const waiting of this.#waiting.values()) waiting.reject(new SessionError(detail ?? this.#describe(end), end));
    this.#waiting.clear();
    this.socket.close();
    this.#resolveEnded(end);
  }
}
