// The Minecraft server's side of a session, played by Bun: for the tests of
// the viewer and for trying its pages without a server.
import { fromBase64 } from "../src/lib/bytes";
import { FrameType, readSalt, SALT_BYTES, saltFrame, SecureChannel } from "../src/lib/session/channel";
import { sessionAddress } from "../src/lib/session/link";
import { prove } from "../relay/proof";
import { CLIENT_PREFIX_BYTES, HOST_PATH } from "../relay/wire";

export interface SimulatedServerOptions<Request, Response> {
	/** Address of the relay, for example ws://127.0.0.1:8080 */
	relay: string;
	token: string;
	/** Names the protocol of the session, as in its keys. */
	purpose: string;
	/** Key of the link, 43 characters of base64url. */
	key: string;
	/** Answers a request, at once or later. Nothing leaves it unanswered. */
	answer: (request: Request) => Response | Promise<Response> | undefined;
}

export async function simulateServer<Request, Response>(options: SimulatedServerOptions<Request, Response>) {
	const session = await sessionAddress(options.key);
	const socket = new WebSocket(`${options.relay}${HOST_PATH}`);
	socket.binaryType = "arraybuffer";
	const channels = new Map<number, SecureChannel>();
	let ready: () => void;
	let refused: (error: Error) => void;
	const opened = new Promise<void>((resolve, reject) => {
		ready = resolve;
		refused = reject;
	});
	let order = Promise.resolve();
	// Answers may be late, but are sealed one after the other.
	let answers = Promise.resolve();

	const send = (client: number, frame: Uint8Array) => {
		const addressed = new Uint8Array(CLIENT_PREFIX_BYTES + frame.length);
		new DataView(addressed.buffer).setUint32(0, client);
		addressed.set(frame, CLIENT_PREFIX_BYTES);
		socket.send(addressed);
	};

	const handle = async (data: string | ArrayBuffer) => {
		if (typeof data === "string") {
			const control = JSON.parse(data);
			if (control.type === "challenge") {
				socket.send(JSON.stringify({ type: "open", session, proof: prove(options.token, control.nonce, session) }));
			}
			if (control.type === "opened") ready();
			if (control.type === "left") channels.delete(control.client);
			return;
		}
		const client = new DataView(data).getUint32(0);
		const frame = new Uint8Array(data.slice(CLIENT_PREFIX_BYTES));
		const channel = channels.get(client);
		if (!channel) {
			const serverSalt = crypto.getRandomValues(new Uint8Array(SALT_BYTES));
			channels.set(
				client,
				await SecureChannel.create(
					{
						purpose: options.purpose,
						key: fromBase64(options.key),
						browserSalt: readSalt(frame, FrameType.hello),
						serverSalt
					},
					"server"
				)
			);
			return send(client, saltFrame(FrameType.welcome, serverSalt));
		}
		let request: Request;
		try {
			request = JSON.parse(await channel.open(frame));
		} catch {
			return socket.send(JSON.stringify({ type: "disconnect", client }));
		}
		void Promise.resolve(options.answer(request)).then((response) => {
			if (response) answers = answers.then(async () => send(client, await channel.seal(JSON.stringify(response))));
		});
	};

	socket.onmessage = ({ data }) => (order = order.then(() => handle(data)));
	socket.onclose = ({ code }) => refused(new Error(`the relay closed the connection: ${code}`));
	await opened;
	return { close: () => socket.close() };
}
