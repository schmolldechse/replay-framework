import { afterAll, describe, expect, test } from "bun:test";
import { serveRelay } from "../testing/relay";
import { DEFAULT_LIMITS, type Peer, RelayHub } from "./hub";
import { TokenBucket } from "./rate";
import { withRelay } from "./serve";
import { createRelay } from "./websocket";
import { prove, proves } from "./proof";
import { CloseCode, HOST_PATH, JOIN_PATH } from "./wire";
import vectors from "../../replay-core/src/test/resources/session-vectors.json";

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

const ID = "abcdefghijklmnopqrstuv";

function session(hub = new RelayHub(), id = ID) {
	const host = new Recorder();
	const connection = hub.host(id, host)!;
	return { hub, host, connection, id };
}

const framed = (client: number, ...bytes: number[]) => new Uint8Array([0, 0, 0, client, ...bytes]);

describe("relay hub", () => {
	test("forwards between the server and each browser", () => {
		const { hub, host, connection, id } = session();
		expect(host.control()).toEqual([{ type: "opened" }]);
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
			{ type: "left", client: 1 }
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
		expect(hub.host("another-session-22-char", refused)).toBeUndefined();
		expect(refused.closedWith).toBe(CloseCode.limit);
	});

	test("opens a session once", () => {
		const { hub, host, id } = session();
		const second = new Recorder();
		expect(hub.host(id, second)).toBeUndefined();
		expect(second.closedWith).toBe(CloseCode.unsupported);
		hub.join(id, new Recorder());
		expect(host.control().at(-1)).toEqual({ type: "joined", client: 1 });
	});

	test("limits browser messages in size, form and rate", () => {
		const limits = { ...DEFAULT_LIMITS, maxClientBytes: 4, clientBurst: 2, clientMessagesPerSecond: 1 };
		const { hub, id } = session(new RelayHub(limits, () => 0));
		for (const [data, code] of [
			[new Uint8Array(5), CloseCode.tooLarge],
			["text", CloseCode.unsupported]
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

describe("proof of the token", () => {
	const { token, nonce, value } = vectors.proof;

	test("is the one the server gives", () => {
		expect(prove(token, nonce, vectors.address)).toBe(value);
	});

	test("fits one token, one question and one session", () => {
		expect(proves(token, nonce, vectors.address, value)).toBe(true);
		expect(proves("another-token-of-servers", nonce, vectors.address, value)).toBe(false);
		expect(proves(token, `${nonce}x`, vectors.address, value)).toBe(false);
		expect(proves(token, nonce, ID, value)).toBe(false);
		for (const other of ["", "short", `${value}AAAA`]) expect(proves(token, nonce, vectors.address, other)).toBe(false);
	});
});

describe("relay over websockets", () => {
	const token = "a-token-of-the-servers";
	const server = serveRelay(0, { token });
	const address = `127.0.0.1:${server.port}`;
	// Not awaited: Bun's stop() does not settle once it has closed a WebSocket.
	afterAll(() => void server.stop(true));

	function open(path: string, at = address) {
		const socket = new WebSocket(`ws://${at}${path}`);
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
			messages.length
				? Promise.resolve(messages.shift()!)
				: new Promise<string | ArrayBuffer>((resolve) => waiting.push(resolve));
		return { socket, receive, opened, closed };
	}

	/** A server that answers the relay's question with a given token. */
	async function introduce(given: string, session = ID, connect: (path: string) => ReturnType<typeof open> = open) {
		const host = connect(HOST_PATH);
		const { type, nonce } = JSON.parse((await host.receive()) as string);
		expect(type).toBe("challenge");
		host.socket.send(JSON.stringify({ type: "open", session, proof: prove(given, nonce, session) }));
		return { ...host, nonce: nonce as string };
	}

	test("connects a server with the token to browsers", async () => {
		const host = await introduce(token);
		expect(JSON.parse((await host.receive()) as string)).toEqual({ type: "opened" });
		const browser = open(JOIN_PATH + ID);
		expect(JSON.parse((await host.receive()) as string)).toEqual({ type: "joined", client: 1 });
		await browser.opened;
		browser.socket.send(new Uint8Array([5]));
		expect(new Uint8Array((await host.receive()) as ArrayBuffer)).toEqual(framed(1, 5));
		host.socket.send(framed(1, 6));
		expect(new Uint8Array((await browser.receive()) as ArrayBuffer)).toEqual(new Uint8Array([6]));
		host.socket.close();
		expect(await browser.closed).toBe(CloseCode.hostGone);
	});

	test("refuses servers that cannot prove the token", async () => {
		expect(await (await introduce("a-token-of-somebody-else")).closed).toBe(CloseCode.unauthorized);
		const first = await introduce(token);
		// What was overheard on one connection opens nothing on the next.
		const overheard = { type: "open", session: ID, proof: prove(token, first.nonce, ID) };
		for (const message of [
			JSON.stringify(overheard),
			"{",
			JSON.stringify({ type: "disconnect", client: 1 }),
			new Uint8Array(4)
		]) {
			const host = open(HOST_PATH);
			await host.receive();
			host.socket.send(message);
			expect(await host.closed).toBe(CloseCode.unauthorized);
		}
		first.socket.close();
	});

	test("refuses unknown sessions", async () => {
		expect(await open(JOIN_PATH + "A".repeat(22)).closed).toBe(CloseCode.unknownSession);
		expect((await fetch(`http://${address}${JOIN_PATH}short`)).status).toBe(404);
	});

	test("leaves every other request to the server it is part of", async () => {
		const relay = createRelay({ token });
		const app = Bun.serve(withRelay({ port: 0, fetch: () => new Response("a page") }, relay));
		expect(await (await fetch(`http://127.0.0.1:${app.port}/inspect`)).text()).toBe("a page");
		expect((await fetch(`http://127.0.0.1:${app.port}${HOST_PATH}`)).status).toBe(426);
		void app.stop(true);
	});

	test("lets go of everybody when it stops", async () => {
		const relay = createRelay({ token });
		const stopping = Bun.serve(withRelay({ port: 0 }, relay));
		const join = (path: string) => open(path, `127.0.0.1:${stopping.port}`);
		const host = await introduce(token, ID, join);
		expect(JSON.parse((await host.receive()) as string)).toEqual({ type: "opened" });
		const browser = join(JOIN_PATH + ID);
		await browser.opened;
		const unproven = join(HOST_PATH);
		await unproven.receive();

		relay.close();
		expect(await host.closed).toBe(CloseCode.goingAway);
		expect(await unproven.closed).toBe(CloseCode.goingAway);
		expect(await browser.closed).toBe(CloseCode.hostGone);
		await stopping.stop();
	});

	test("needs a token of enough length", () => {
		expect(() => serveRelay(0, { token: "short" })).toThrow("at least");
	});
});
