import { afterAll, describe, expect, test } from "bun:test";
import { serve } from "../../../relay/server";
import { sampleEditor } from "../../../testing/sample-editor";
import { simulateServer } from "../../../testing/simulated-server";
import type { SessionEnd } from "../session/client";
import { SessionError } from "../session/client";
import { relayUrl } from "../session/link";
import { EDITOR, EditorClient } from "./client";
import { type Editing, EditorController } from "./controller";
import { rows, setTitle, setValue, title } from "./form";

/** A connection straight to the sample editor, with an end the test chooses. */
function connection(server: ReturnType<typeof sampleEditor>) {
	let finish: (end: SessionEnd) => void;
	const ended = new Promise<SessionEnd>((resolve) => (finish = resolve));
	const refuse = <T>(make: () => T) => {
		try {
			return Promise.resolve(make());
		} catch (error) {
			return Promise.reject(new SessionError((error as Error).message));
		}
	};
	const editing: Editing = {
		ended,
		overview: () => refuse(server.overview),
		history: (before) => refuse(() => server.history(before)),
		propose: (draft) => refuse(() => server.propose(draft)),
		outcome: (code) => server.outcome(code),
		close: () => {}
	};
	return { editing, end: (end: SessionEnd) => finish(end) };
}

const settled = () => Bun.sleep(5);

async function opened(revisions = 60) {
	const server = sampleEditor(revisions);
	const links: ReturnType<typeof connection>[] = [];
	const controller = new EditorController(async () => {
		links.push(connection(server));
		return links.at(-1)!.editing;
	});
	await controller.connect();
	await settled();
	return { server, controller, links };
}

describe("editor page", () => {
	test("saves, waits for the server and shows what was written", async () => {
		const { server, controller } = await opened();
		controller.edit((form) => setTitle(form, "Grand final"));
		await controller.save();
		expect(controller.state.pending?.code).toBe(server.pending()!);
		expect(controller.state.pending?.changes).toEqual([{ field: "title", before: "Final, round 3", after: "Grand final" }]);
		server.confirm();
		await settled();
		const { form, notice, pending, history } = controller.state;
		expect([pending, notice?.tone, notice?.text]).toEqual([undefined, "done", "Written as revision 61."]);
		expect([form!.base.title, form!.title, form!.moved]).toEqual(["Grand final", undefined, []]);
		expect(history.revisions[0]!.revision).toBe(61);
	});

	test("keeps the edits when the server discards", async () => {
		const { server, controller } = await opened();
		controller.edit((form) => setTitle(form, "Mine"));
		await controller.save();
		server.discard();
		await settled();
		expect(controller.state.notice?.text).toContain("discarded");
		expect(title(controller.state.form!)).toBe("Mine");
	});

	test("waits for the newer code after saving again", async () => {
		const { server, controller } = await opened();
		controller.edit((form) => setTitle(form, "One"));
		await controller.save();
		const first = controller.state.pending!.code;
		controller.edit((form) => setTitle(form, "Two"));
		await controller.save();
		await settled();
		expect(controller.state.pending!.code).not.toBe(first);
		expect(controller.state.notice).toBeUndefined();
		server.confirm();
		await settled();
		expect(controller.state.form!.base.title).toBe("Two");
	});

	test("keeps the edits over a state that moved, at saving and at confirming", async () => {
		const { server, controller } = await opened();
		controller.edit((form) => setTitle(form, "Mine"));
		server.interfere("Theirs");
		await controller.save();
		expect(controller.state.notice?.text).toContain("changed meanwhile");
		expect([title(controller.state.form!), controller.state.form!.moved]).toEqual(["Mine", ["title"]]);
		await controller.save();
		server.interfere("Theirs again");
		server.confirm();
		await settled();
		expect(controller.state.notice?.text).toContain("nothing was written");
		expect([title(controller.state.form!), controller.state.form!.base.revision]).toEqual(["Mine", 62]);
	});

	test("watches the code again after a lost connection", async () => {
		const { server, controller, links } = await opened();
		controller.edit((form) => setValue(form, "example:category", [], "mine"));
		await controller.save();
		links[0]!.end("CONNECTION_LOST");
		await settled();
		expect([controller.state.phase, controller.state.pending === undefined]).toEqual(["ended", false]);
		controller.edit((form) => setTitle(form, "ignored while ended"));
		expect(title(controller.state.form!)).toBe("Final, round 3");
		await controller.connect();
		server.confirm();
		await settled();
		expect(controller.state.notice?.tone).toBe("done");
		expect(rows(controller.state.form!)[0]!.value).toBe("mine");
	});

	test("voids the code with the end of the session", async () => {
		const { controller, links } = await opened();
		controller.edit((form) => setTitle(form, "Late"));
		await controller.save();
		links[0]!.end("STOPPED");
		await settled();
		expect([controller.state.pending, controller.state.message]).toEqual([undefined, "The editor was stopped on the server."]);
		expect(title(controller.state.form!)).toBe("Late");
	});

	test("takes the state the recording left back into the form", async () => {
		const { controller } = await opened(3);
		await controller.loadHistory(true);
		const recorded = controller.state.history.revisions.at(-1)!;
		expect([recorded.revision, recorded.operation]).toEqual([0, "RECORDED"]);
		controller.take(recorded);
		expect(controller.state.form?.title).toBe("Round 7");
	});

	test("loads the history in pages", async () => {
		const { controller } = await opened(70);
		expect([controller.state.history.revisions.length, controller.state.history.next]).toEqual([50, 21]);
		await controller.loadHistory();
		expect([controller.state.history.revisions.length, controller.state.history.next]).toEqual([71, undefined]);
	});
});

describe("an editor through the relay", () => {
	const token = "a-token-of-the-servers";
	const relay = serve({ port: 0, relay: { token } });
	// Not awaited: Bun's stop() does not settle once it has closed a WebSocket.
	afterAll(() => void relay.stop(true));

	test("proposes and hears of the confirmation, in messages that fit the schema", async () => {
		const server = sampleEditor();
		const key = "k".repeat(43);
		const simulated = await simulateServer({
			relay: `ws://localhost:${relay.port}`,
			token,
			key,
			purpose: EDITOR.purpose,
			answer: server.answer
		});
		const client = await EditorClient.connect(
			{ session: simulated.session, key },
			{ url: relayUrl(`http://localhost:${relay.port}/`, simulated.session) }
		);
		const overview = await client.overview();
		expect(overview.fields).toHaveLength(7);
		expect((await client.history()).revisions).toHaveLength(50);
		expect(client.propose({ revision: 1, title: "stale" })).rejects.toThrow("load it again");
		const proposal = await client.propose({ revision: overview.revision, title: "Over the relay" });
		const outcome = client.outcome(proposal.code);
		// An answer that comes late must not hold up the ones asked after it.
		expect((await client.overview()).title).toBe("Final, round 3");
		server.confirm();
		expect(await outcome).toEqual({ outcome: "APPLIED", revision: 61 });
		client.close();
		simulated.close();
	});
});
