import { afterAll, describe, expect, test } from "bun:test";
import { serve } from "../../../server/server";
import { CLIENT_PREFIX_BYTES, HOST_PATH } from "../../../server/relay/wire";
import vectors from "../../../../replay-core/src/test/resources/inspector-vectors.json";
import { fromBase64 } from "../bytes";
import type { InspectorRequest, InspectorResponse } from "../generated/inspector";
import { FrameType, readSalt, saltFrame, SecureChannel } from "./channel";
import { InspectorClient, InspectorError } from "./client";
import { parseInspectorLink, relayUrl } from "./link";

const handshake = {
  key: fromBase64(vectors.key),
  session: vectors.session,
  browserSalt: fromBase64(vectors.browserSalt),
  serverSalt: fromBase64(vectors.serverSalt),
};

describe("secure channel", () => {
  test("opens the messages the server knows", async () => {
    for (const [role, vector] of [["server", vectors.toServer], ["browser", vectors.toBrowser]] as const) {
      const channel = await SecureChannel.create(handshake, role);
      expect(await channel.open(fromBase64(vector.frame))).toBe(vector.text);
    }
  });

  test("refuses a repeated message", async () => {
    const channel = await SecureChannel.create(handshake, "server");
    await channel.open(fromBase64(vectors.toServer.frame));
    expect(channel.open(fromBase64(vectors.toServer.frame))).rejects.toThrow("does not open");
  });
});

describe("inspector link", () => {
  const key = "k".repeat(43);

  test("names the session and the key", () => {
    expect(parseInspectorLink(`#/i/${vectors.session}?k=${key}`)).toEqual({ session: vectors.session, key });
    expect(parseInspectorLink(`#/i/short?k=${key}`)).toBeUndefined();
  });

  test("leads to the relay below the viewer", () => {
    expect(relayUrl("https://viewer.example/replays/#/i/x", vectors.session))
      .toBe(`wss://viewer.example/replays/relay/join/${vectors.session}`);
    expect(relayUrl("http://localhost:8080/", vectors.session))
      .toBe(`ws://localhost:8080/relay/join/${vectors.session}`);
  });
});

describe("inspector client through the relay", () => {
  const token = "a-token-of-the-servers";
  const relay = serve({ port: 0, dist: import.meta.dir, relay: { token } });
  // Not awaited: Bun's stop() does not settle once it has closed a WebSocket.
  afterAll(() => void relay.stop(true));

  const key = "A".repeat(43);

  /** The Minecraft server's side, answering from a script. */
  async function server(answer: (request: InspectorRequest) => InspectorResponse | undefined) {
    const socket = new WebSocket(`ws://127.0.0.1:${relay.port}${HOST_PATH}`,
      { headers: { Authorization: `Bearer ${token}` } } as unknown as string[]);
    socket.binaryType = "arraybuffer";
    const channels = new Map<number, SecureChannel>();
    let named: (session: string) => void;
    const session = new Promise<string>((resolve) => (named = resolve));
    let order = Promise.resolve();
    const send = (client: number, frame: Uint8Array) => {
      const addressed = new Uint8Array(CLIENT_PREFIX_BYTES + frame.length);
      new DataView(addressed.buffer).setUint32(0, client);
      addressed.set(frame, CLIENT_PREFIX_BYTES);
      socket.send(addressed);
    };
    const handle = async (data: string | ArrayBuffer) => {
      if (typeof data === "string") {
        const control = JSON.parse(data);
        if (control.type === "session") named(control.id);
        return;
      }
      const client = new DataView(data).getUint32(0);
      const frame = new Uint8Array(data.slice(CLIENT_PREFIX_BYTES));
      const channel = channels.get(client);
      if (!channel) {
        const serverSalt = crypto.getRandomValues(new Uint8Array(16));
        channels.set(client, await SecureChannel.create({
          key: fromBase64(key),
          session: await session,
          browserSalt: readSalt(frame, FrameType.hello),
          serverSalt,
        }, "server"));
        return send(client, saltFrame(FrameType.welcome, serverSalt));
      }
      let request: InspectorRequest;
      try {
        request = JSON.parse(await channel.open(frame));
      } catch {
        return socket.send(JSON.stringify({ type: "disconnect", client }));
      }
      const response = answer(request);
      if (response) send(client, await channel.seal(JSON.stringify(response)));
    };
    socket.onmessage = ({ data }) => (order = order.then(() => handle(data)));
    return { session: await session, close: () => socket.close() };
  }

  const connect = (session: string, secret = key) =>
    InspectorClient.connect({ session, key: secret }, { url: `ws://127.0.0.1:${relay.port}/relay/join/${session}` });

  const overview = { replayId: "r", durationNanos: 1, tracks: [], packetTypes: [] };

  test("asks and is answered", async () => {
    const host = await server((request) => {
      if (request.type === "overview") return { type: "overview", request: request.request, overview };
      if (request.type === "packets") return { type: "packets", request: request.request, page: { packets: [] } };
      return { type: "error", request: request.request, message: "there is no such packet" };
    });
    const client = await connect(host.session);

    const [first, page] = await Promise.all([client.overview(), client.packets({ track: 0 })]);
    expect(first).toEqual(overview);
    expect(page).toEqual({ packets: [] });
    expect(client.packet({ track: 0, segment: 0, frame: 9 })).rejects.toThrow("there is no such packet");

    host.close();
    expect(await client.ended).toBe("SERVER_GONE");
    expect(client.overview()).rejects.toBeInstanceOf(InspectorError);
  });

  test("passes on why the server ended the session", async () => {
    const host = await server(() => ({ type: "ended", reason: "IDLE" }));
    const client = await connect(host.session);

    expect(client.overview()).rejects.toThrow("nothing was asked");
    expect(await client.ended).toBe("IDLE");
    host.close();
  });

  test("is refused with another key", async () => {
    const host = await server(() => undefined);
    const client = await connect(host.session, "B".repeat(43));

    expect(client.overview()).rejects.toBeInstanceOf(InspectorError);
    expect(await client.ended).toBe("REJECTED");
    host.close();
  });

  test("refuses answers outside the schema", async () => {
    const host = await server((request) => ({ type: "overview", request: request.request }) as InspectorResponse);
    const client = await connect(host.session);

    expect(client.overview()).rejects.toBeInstanceOf(InspectorError);
    expect(await client.ended).toBe("PROTOCOL");
    host.close();
  });

  test("learns that there is no session", async () => {
    expect(connect("x".repeat(22))).rejects.toThrow("no such inspection");
  });
});
