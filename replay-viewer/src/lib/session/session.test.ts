import { afterAll, describe, expect, test } from "bun:test";
import { serve } from "../../../server/server";
import { simulateServer } from "../../../testing/simulated-server";
import vectors from "../../../../replay-core/src/test/resources/session-vectors.json";
import { fromBase64 } from "../bytes";
import type { InspectorRequest, InspectorResponse } from "../generated/inspector";
import { INSPECTOR, InspectorClient } from "../inspect/client";
import { SecureChannel } from "./channel";
import { SessionError } from "./client";
import { parseSessionLink, relayUrl } from "./link";

const handshake = {
  purpose: INSPECTOR.purpose,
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

  test("keeps the keys of one protocol from another", async () => {
    const channel = await SecureChannel.create({ ...handshake, purpose: "edit" }, "server");
    expect(channel.open(fromBase64(vectors.toServer.frame))).rejects.toThrow("does not open");
  });

  test("refuses a repeated message", async () => {
    const channel = await SecureChannel.create(handshake, "server");
    await channel.open(fromBase64(vectors.toServer.frame));
    expect(channel.open(fromBase64(vectors.toServer.frame))).rejects.toThrow("does not open");
  });
});

describe("session link", () => {
  const key = "k".repeat(43);

  test("names the session and the key", () => {
    expect(parseSessionLink("i", `#/i/${vectors.session}?k=${key}`)).toEqual({ session: vectors.session, key });
    expect(parseSessionLink("e", `#/i/${vectors.session}?k=${key}`)).toBeUndefined();
    expect(parseSessionLink("i", `#/i/short?k=${key}`)).toBeUndefined();
  });

  test("leads to the relay below the viewer", () => {
    expect(relayUrl("https://viewer.example/replays/#/i/x", vectors.session))
      .toBe(`wss://viewer.example/replays/relay/join/${vectors.session}`);
    expect(relayUrl("http://localhost:8080/", vectors.session))
      .toBe(`ws://localhost:8080/relay/join/${vectors.session}`);
  });
});

describe("a session through the relay", () => {
  const token = "a-token-of-the-servers";
  const relay = serve({ port: 0, dist: import.meta.dir, relay: { token } });
  // Not awaited: Bun's stop() does not settle once it has closed a WebSocket.
  afterAll(() => void relay.stop(true));

  const key = "A".repeat(43);

  const server = (answer: (request: InspectorRequest) => InspectorResponse | undefined) =>
    simulateServer({ relay: `ws://127.0.0.1:${relay.port}`, token, key, purpose: INSPECTOR.purpose, answer });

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
    expect(client.overview()).rejects.toBeInstanceOf(SessionError);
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

    expect(client.overview()).rejects.toBeInstanceOf(SessionError);
    expect(await client.ended).toBe("REJECTED");
    host.close();
  });

  test("refuses answers outside the schema", async () => {
    const host = await server((request) => ({ type: "overview", request: request.request }) as InspectorResponse);
    const client = await connect(host.session);

    expect(client.overview()).rejects.toBeInstanceOf(SessionError);
    expect(await client.ended).toBe("PROTOCOL");
    host.close();
  });

  test("learns that there is no session", async () => {
    expect(connect("x".repeat(22))).rejects.toThrow("no such inspection");
  });
});
