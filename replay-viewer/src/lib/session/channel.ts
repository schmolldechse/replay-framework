// The end-to-end encryption of a session, the counterpart of the server's
// SecureChannel. Frames are
//
//   version 1 byte (1)
//   type    1 byte  1 hello: the browser's 16 byte salt
//                   2 welcome: the server's 16 byte salt
//                   3 sealed: AES-256-GCM over a gzipped JSON message
//
// Each direction has its own key, derived with HKDF-SHA256 from the link's
// key, both salts, the session and the purpose, which names the protocol. The nonce counts the messages of a
// direction and is not sent, so a dropped, repeated or reordered message
// fails to decrypt.
import { gunzipText, gzip } from "../bytes";

export const PROTOCOL = 1;
export const FrameType = { hello: 1, welcome: 2, sealed: 3 } as const;
export const SALT_BYTES = 16;

export type Role = "browser" | "server";

export class ChannelError extends Error {}

export interface Handshake {
  /** Names the protocol spoken, so that its keys fit no other. */
  purpose: string;
  key: Uint8Array<ArrayBuffer>;
  session: string;
  browserSalt: Uint8Array<ArrayBuffer>;
  serverSalt: Uint8Array<ArrayBuffer>;
}

export function saltFrame(type: typeof FrameType.hello | typeof FrameType.welcome, salt: Uint8Array): Uint8Array<ArrayBuffer> {
  const frame = new Uint8Array(2 + salt.length);
  frame.set([PROTOCOL, type]);
  frame.set(salt, 2);
  return frame;
}

function checkHeader(frame: Uint8Array, type: number): void {
  if (frame.length < 2) throw new ChannelError("The server sent an empty message.");
  if (frame[0] !== PROTOCOL) {
    throw new ChannelError(`The server speaks version ${frame[0]} of the protocol; this viewer speaks ${PROTOCOL}.`);
  }
  if (frame[1] !== type) throw new ChannelError("The server sent a message out of order.");
}

export function readSalt(frame: Uint8Array<ArrayBuffer>, type: typeof FrameType.hello | typeof FrameType.welcome): Uint8Array<ArrayBuffer> {
  checkHeader(frame, type);
  if (frame.length !== 2 + SALT_BYTES) throw new ChannelError("The handshake has the wrong length.");
  return frame.slice(2);
}

function nonce(sequence: number): Uint8Array<ArrayBuffer> {
  const bytes = new Uint8Array(12);
  new DataView(bytes.buffer).setBigUint64(4, BigInt(sequence));
  return bytes;
}

export class SecureChannel {
  #sent = 0;
  #received = 0;
  readonly #header = new Uint8Array([PROTOCOL, FrameType.sealed]);

  private constructor(
    private readonly sendKey: CryptoKey,
    private readonly receiveKey: CryptoKey,
    private readonly maxMessageBytes: number,
  ) {}

  static async create(handshake: Handshake, role: Role, maxMessageBytes = 64 * 1024 * 1024): Promise<SecureChannel> {
    const master = await crypto.subtle.importKey("raw", handshake.key, "HKDF", false, ["deriveKey"]);
    const salt = new Uint8Array([...handshake.browserSalt, ...handshake.serverSalt]);
    const derive = (direction: "to-server" | "to-browser") =>
      crypto.subtle.deriveKey(
        {
          name: "HKDF",
          hash: "SHA-256",
          salt,
          info: new TextEncoder().encode(`replay-${handshake.purpose}/${PROTOCOL}|${handshake.session}|${direction}`),
        },
        master,
        { name: "AES-GCM", length: 256 },
        false,
        ["encrypt", "decrypt"],
      );
    const [toServer, toBrowser] = await Promise.all([derive("to-server"), derive("to-browser")]);
    return role === "browser"
      ? new SecureChannel(toServer, toBrowser, maxMessageBytes)
      : new SecureChannel(toBrowser, toServer, maxMessageBytes);
  }

  /** Encrypts the next message; frames must be sent in the order of the calls. */
  async seal(message: string): Promise<Uint8Array<ArrayBuffer>> {
    const sequence = this.#sent++;
    const compressed = await gzip(new TextEncoder().encode(message));
    const encrypted = await crypto.subtle.encrypt(
      { name: "AES-GCM", iv: nonce(sequence), additionalData: this.#header },
      this.sendKey,
      compressed,
    );
    const frame = new Uint8Array(2 + encrypted.byteLength);
    frame.set(this.#header);
    frame.set(new Uint8Array(encrypted), 2);
    return frame;
  }

  /** Decrypts the next message; frames must be given in the order they arrived. */
  async open(frame: Uint8Array<ArrayBuffer>): Promise<string> {
    checkHeader(frame, FrameType.sealed);
    const sequence = this.#received++;
    let compressed: ArrayBuffer;
    try {
      compressed = await crypto.subtle.decrypt(
        { name: "AES-GCM", iv: nonce(sequence), additionalData: this.#header },
        this.receiveKey,
        frame.subarray(2),
      );
    } catch {
      throw new ChannelError("A message does not open with the key of this link.");
    }
    return gunzipText(compressed, this.maxMessageBytes);
  }
}
