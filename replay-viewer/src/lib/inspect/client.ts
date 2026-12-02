// A browser's connection to one inspection session: handshake, requests with
// their answers, and why it ended. It knows nothing of the views.
import { CloseCode } from "../../../server/relay/wire";
import { fromBase64 } from "../bytes";
import type {
  EndReason,
  InspectionOverview,
  InspectorRequest,
  InspectorResponse,
  PacketDetail,
  PacketPage,
  PacketQuery,
  PacketRef,
} from "../generated/inspector";
import { inspectorResponse } from "../generated/validators";
import { problem } from "../validate";
import { ChannelError, FrameType, readSalt, SALT_BYTES, saltFrame, SecureChannel } from "./channel";
import type { InspectorLink } from "./link";

/** Why a connection ended: said by the server, or seen on the connection. */
export type InspectorEnd =
  | EndReason
  | "CLOSED"
  | "UNKNOWN_SESSION"
  | "SERVER_GONE"
  | "REJECTED"
  | "LIMIT"
  | "CONNECTION_LOST"
  | "PROTOCOL";

const TEXTS: Record<InspectorEnd, string> = {
  STOPPED: "The inspection was stopped on the server.",
  NO_BROWSER: "The inspection ended because no browser connected in time.",
  BROWSERS_GONE: "The inspection ended after the last browser had left.",
  IDLE: "The inspection ended because nothing was asked for a while.",
  RELAY_LOST: "The server lost its connection to the relay.",
  SHUTDOWN: "The server is shutting down.",
  CLOSED: "The connection was closed.",
  UNKNOWN_SESSION: "There is no such inspection. It has ended, or the link is incomplete.",
  SERVER_GONE: "The server left the relay.",
  REJECTED: "The server refused the connection. Copy the whole link again.",
  LIMIT: "The relay closed the connection because of too many requests.",
  CONNECTION_LOST: "The connection to the relay was lost.",
  PROTOCOL: "The server and this viewer do not understand each other.",
};

export function describeEnd(end: InspectorEnd): string {
  return TEXTS[end];
}

export class InspectorError extends Error {
  constructor(
    message: string,
    /** Set when the connection has ended. */
    readonly end?: InspectorEnd,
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

type Answer = Exclude<InspectorResponse, { type: "ended" | "error" }>;
type RequestBody = InspectorRequest extends infer R ? (R extends InspectorRequest ? Omit<R, "request"> : never) : never;

interface Waiting {
  type: Answer["type"];
  resolve(answer: Answer): void;
  reject(error: InspectorError): void;
}

const ENDS_BY_CODE: Record<number, InspectorEnd> = {
  [CloseCode.unknownSession]: "UNKNOWN_SESSION",
  [CloseCode.hostGone]: "SERVER_GONE",
  [CloseCode.rejected]: "REJECTED",
  [CloseCode.limit]: "LIMIT",
};

export class InspectorClient {
  /** Settles once, when the connection has ended for whatever reason. */
  readonly ended: Promise<InspectorEnd>;
  readonly #waiting = new Map<number, Waiting>();
  #resolveEnded!: (end: InspectorEnd) => void;
  #end?: InspectorEnd;
  #channel?: SecureChannel;
  #lastRequest = 0;
  // Sealing and opening are asynchronous but must keep the order of messages.
  #outgoing: Promise<void> = Promise.resolve();
  #incoming: Promise<void> = Promise.resolve();

  private constructor(private readonly socket: Socket) {
    this.ended = new Promise((resolve) => (this.#resolveEnded = resolve));
  }

  static async connect(link: InspectorLink, options: ConnectOptions): Promise<InspectorClient> {
    if (!globalThis.crypto?.subtle) {
      throw new InspectorError("The browser can only decrypt on https or localhost. Open the viewer there.", "PROTOCOL");
    }
    const socket = (options.socket ?? ((url) => new WebSocket(url) as unknown as Socket))(options.url);
    const client = new InspectorClient(socket);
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
      throw new InspectorError(describeEnd(end), end);
    });
    await Promise.race([welcome, failed]);
    return client;
  }

  async overview(): Promise<InspectionOverview> {
    return (await this.#ask({ type: "overview" }, "overview")).overview;
  }

  async packets(query: PacketQuery): Promise<PacketPage> {
    return (await this.#ask({ type: "packets", query }, "packets")).page;
  }

  async packet(ref: PacketRef): Promise<PacketDetail> {
    return (await this.#ask({ type: "packet", ref }, "packet")).packet;
  }

  close(): void {
    this.#finish("CLOSED");
  }

  #ask<T extends Answer["type"]>(body: RequestBody, type: T): Promise<Extract<Answer, { type: T }>> {
    if (this.#end) return Promise.reject(new InspectorError(describeEnd(this.#end), this.#end));
    const request = ++this.#lastRequest;
    const answer = new Promise<Answer>((resolve, reject) => this.#waiting.set(request, { type, resolve, reject }));
    this.#outgoing = this.#outgoing
      .then(async () => {
        const frame = await this.#channel!.seal(JSON.stringify({ ...body, request }));
        if (!this.#end) this.socket.send(frame);
      })
      .catch(() => this.#finish("CONNECTION_LOST"));
    return answer as Promise<Extract<Answer, { type: T }>>;
  }

  #accept(text: string): void {
    const document: unknown = JSON.parse(text);
    const wrong = problem(inspectorResponse, document);
    if (wrong) throw new ChannelError(`The server sent a message this viewer does not know. ${wrong}`);
    const message = document as InspectorResponse;
    if (message.type === "ended") return this.#finish(message.reason);
    const waiting = this.#waiting.get(message.request);
    if (!waiting) return;
    this.#waiting.delete(message.request);
    if (message.type === "error") waiting.reject(new InspectorError(message.message));
    else if (message.type === waiting.type) waiting.resolve(message);
    else throw new ChannelError("The server answered another question.");
  }

  #finish(end: InspectorEnd, detail?: string): void {
    if (this.#end) return;
    this.#end = end;
    for (const waiting of this.#waiting.values()) waiting.reject(new InspectorError(detail ?? describeEnd(end), end));
    this.#waiting.clear();
    this.socket.close();
    this.#resolveEnded(end);
  }
}
