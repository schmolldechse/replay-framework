import { afterAll, describe, expect, test } from "bun:test";
import { serve } from "../server";
import { DEFAULT_LIMITS, type Peer, RelayHub } from "./hub";
import { TokenBucket } from "./rate";
import { CloseCode, HOST_PATH, JOIN_PATH, SESSION_ID } from "./wire";

class Recorder implements Peer {
  sent: (string | Uint8Array)[] = [];
  closedWith?: number;
  send(data: string | Uint8Array) {
    this.sent.push(data);
  }
  close(code: number) {
    this.closedWith = code;
  }
  control() {
    return this.sent.filter((data) => typeof data === "string").map((data) => JSON.parse(data));
  }
}

function session(hub = new RelayHub()) {
  const host = new Recorder();
  const connection = hub.host(host)!;
  return { hub, host, connection, id: host.control()[0].id as string };
}

const framed = (client: number, ...bytes: number[]) => new Uint8Array([0, 0, 0, client, ...bytes]);

describe("relay hub", () => {
  test("forwards between the server and each browser", () => {
    const { hub, host, connection, id } = session();
    expect(id).toMatch(SESSION_ID);
    const first = new Recorder();
    const second = new Recorder();
    const one = hub.join(id, first)!;
    hub.join(id, second);

    one.receive(new Uint8Array([7, 8]));
    expect(host.sent.at(-1)).toEqual(framed(1, 7, 8));
    connection.receive(framed(2, 9));
    expect(second.sent).toEqual([new Uint8Array([9])]);
    expect(first.sent).toEqual([]);

    one.closed();
    one.closed();
    expect(host.control().slice(1)).toEqual([
      { type: "joined", client: 1 },
      { type: "joined", client: 2 },
      { type: "left", client: 1 },
    ]);
  });

  test("lets the server close a browser", () => {
    const { hub, host, connection, id } = session();
    const browser = new Recorder();
    hub.join(id, browser);
    connection.receive(JSON.stringify({ type: "disconnect", client: 1 }));
    expect(browser.closedWith).toBe(CloseCode.rejected);
    expect(host.control().at(-1)).toEqual({ type: "left", client: 1 });
  });

  test("ends a session with its server", () => {
    const { hub, connection, id } = session();
    const browser = new Recorder();
    hub.join(id, browser);
    connection.closed();
    expect(browser.closedWith).toBe(CloseCode.hostGone);
    expect(hub.sessions).toBe(0);
    const late = new Recorder();
    expect(hub.join(id, late)).toBeUndefined();
    expect(late.closedWith).toBe(CloseCode.unknownSession);
  });

  test("limits sessions", () => {
    const hub = new RelayHub({ ...DEFAULT_LIMITS, maxSessions: 1 });
    session(hub);
    const refused = new Recorder();
    expect(hub.host(refused)).toBeUndefined();
    expect(refused.closedWith).toBe(CloseCode.limit);
  });

  test("limits browser messages in size, form and rate", () => {
    const limits = { ...DEFAULT_LIMITS, maxClientBytes: 4, clientBurst: 2, clientMessagesPerSecond: 1 };
    const { hub, id } = session(new RelayHub(limits, () => 0));
    for (const [data, code] of [
      [new Uint8Array(5), CloseCode.tooLarge],
      ["text", CloseCode.unsupported],
    ] as const) {
      const browser = new Recorder();
      hub.join(id, browser)!.receive(data);
      expect(browser.closedWith).toBe(code);
    }
    const eager = new Recorder();
    const connection = hub.join(id, eager)!;
    for (let sent = 0; sent < 3; sent++) connection.receive(new Uint8Array(1));
    expect(eager.closedWith).toBe(CloseCode.limit);
  });

  test("ends a session whose server sends nonsense", () => {
    for (const data of ["{", JSON.stringify({ type: "other" }), new Uint8Array(2)]) {
      const { hub, host, connection } = session();
      connection.receive(data);
      expect(host.closedWith).toBe(CloseCode.unsupported);
      expect(hub.sessions).toBe(0);
    }
  });
});

describe("token bucket", () => {
  test("refills with time", () => {
    let time = 0;
    const bucket = new TokenBucket(2, 2, () => time);
    expect([bucket.take(), bucket.take(), bucket.take()]).toEqual([true, true, false]);
    time = 500;
    expect([bucket.take(), bucket.take()]).toEqual([true, false]);
  });
});

describe("relay over websockets", () => {
  const token = "a-token-of-the-servers";
  const server = serve({ port: 0, dist: import.meta.dir, relay: { token } });
  const address = `127.0.0.1:${server.port}`;
  // Not awaited: Bun's stop() does not settle once it has closed a WebSocket.
  afterAll(() => void server.stop(true));

  function open(path: string, headers?: Record<string, string>) {
    // Bun's WebSocket takes headers, which the browser's does not.
    const socket = new WebSocket(`ws://${address}${path}`, { headers } as unknown as string[]);
    socket.binaryType = "arraybuffer";
    const messages: (string | ArrayBuffer)[] = [];
    const waiting: ((message: string | ArrayBuffer) => void)[] = [];
    socket.onmessage = ({ data }) => {
      const next = waiting.shift();
      if (next) next(data);
      else messages.push(data);
    };
    const opened = new Promise<void>((resolve) => (socket.onopen = () => resolve()));
    const closed = new Promise<number>((resolve) => (socket.onclose = ({ code }) => resolve(code)));
    const receive = () =>
      messages.length ? Promise.resolve(messages.shift()!) : new Promise<string | ArrayBuffer>((resolve) => waiting.push(resolve));
    return { socket, receive, opened, closed };
  }

  test("connects a server with the token to browsers", async () => {
    const host = open(HOST_PATH, { Authorization: `Bearer ${token}` });
    const { id } = JSON.parse((await host.receive()) as string);
    const browser = open(JOIN_PATH + id);
    expect(JSON.parse((await host.receive()) as string)).toEqual({ type: "joined", client: 1 });
    await browser.opened;
    browser.socket.send(new Uint8Array([5]));
    expect(new Uint8Array((await host.receive()) as ArrayBuffer)).toEqual(framed(1, 5));
    host.socket.send(framed(1, 6));
    expect(new Uint8Array((await browser.receive()) as ArrayBuffer)).toEqual(new Uint8Array([6]));
    host.socket.close();
    expect(await browser.closed).toBe(CloseCode.hostGone);
  });

  test("refuses servers without the token and unknown sessions", async () => {
    for (const headers of [undefined, { Authorization: "Bearer wrong" }]) {
      const response = await fetch(`http://${address}${HOST_PATH}`, { headers });
      expect(response.status).toBe(401);
    }
    expect(await open(JOIN_PATH + "A".repeat(22)).closed).toBe(CloseCode.unknownSession);
    expect((await fetch(`http://${address}${JOIN_PATH}short`)).status).toBe(404);
  });

  test("is off without a token", async () => {
    const plain = serve({ port: 0, dist: import.meta.dir });
    try {
      expect((await fetch(`http://127.0.0.1:${plain.port}${HOST_PATH}`)).status).toBe(404);
    } finally {
      plain.stop(true);
    }
    expect(() => serve({ port: 0, dist: import.meta.dir, relay: { token: "short" } })).toThrow("at least");
  });
});
