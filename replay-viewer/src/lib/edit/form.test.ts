import { describe, expect, test } from "bun:test";
import { sampleEditor } from "../../../testing/sample-editor";
import {
	addValue,
	DESCRIPTION,
	dirty,
	draft,
	newForm,
	rebase,
	removeValue,
	reset,
	rows,
	setJson,
	setTitle,
	setValue,
	take,
	TITLE,
	toggleJson,
	tooLarge
} from "./form";
import { Num } from "./value";

const fresh = () => {
	const server = sampleEditor();
	return { server, form: newForm(server.overview()) };
};
const row = (form: ReturnType<typeof newForm>, key: string) => rows(form).find((entry) => entry.key === `example:${key}`)!;

describe("editor form", () => {
	test("holds values as trees, numbers as their text", () => {
		const { form } = fresh();
		expect(row(form, "category").value).toBe("tournament");
		expect(row(form, "seed").value).toEqual(new Num("9007199254740993"));
		expect(row(form, "mode").value).toBeUndefined();
		expect(row(form, "match").jsonOnly).toBeFalse();
		expect(row(form, "notes").jsonOnly).toBeTrue();
		expect(dirty(form)).toBeFalse();
		expect(draft(form)).toBeUndefined();
	});

	test("proposes only what changed, large numbers untouched", () => {
		let { form } = fresh();
		form = setValue(form, "example:category", [], "tournament");
		form = setValue(form, "example:seed", [], new Num("9007199254740995"));
		form = addValue(form, "example:mode");
		form = removeValue(form, "example:ranked");
		form = setTitle(form, "Grand final");
		expect(draft(form)).toEqual({
			revision: 60,
			title: "Grand final",
			set: { "example:seed": "9007199254740995", "example:mode": '"SOLO"' },
			remove: ["example:ranked"]
		});
	});

	test("changes a part deep in a tree and leaves the rest as it was", () => {
		let { form } = fresh();
		form = setValue(form, "example:match", ["rounds", 1, "winner"], "RED");
		form = setValue(form, "example:match", ["overtime"], undefined);
		form = setValue(form, "example:match", ["highlights"], undefined);
		expect(draft(form)!.set!["example:match"]).toBe(
			'{"map":"castle","teams":{"RED":{"name":"Red","members":["0b9f3c1e-8a2d-4f7b-9c10-2e5d7a41b6f2"]}},' +
				'"rounds":[{"number":1,"winner":"RED"},{"number":2,"winner":"RED"}]}'
		);
	});

	test("holds back what cannot be read and says where", () => {
		let { form } = fresh();
		form = setValue(form, "example:match", ["rounds", 0, "number"], new Num("one"));
		expect(row(form, "match").problems).toEqual([{ path: ["rounds", 0, "number"], message: "Enter a whole number." }]);
		expect(draft(form)).toBeUndefined();
		form = setJson(reset(form, "example:match"), "example:notes", "{referee:");
		expect(row(form, "notes").problems[0]!.message).toContain("JSON");
		expect(draft(setTitle(reset(form, "example:notes"), "  "))).toBeUndefined();
	});

	test("switches between fields and JSON and keeps what does not fit as JSON", () => {
		let { form } = fresh();
		form = toggleJson(form, "example:match");
		expect(row(form, "match").json).toContain('"map": "castle"');
		expect(row(form, "match").changed).toBeFalse();
		form = setJson(form, "example:match", '{"map":7}');
		expect(row(form, "match").jsonOnly).toBeTrue();
		expect(draft(form)!.set).toEqual({ "example:match": '{"map":7}' });
	});

	test("lays edits over a newer state and marks what moved there", () => {
		let { server, form } = fresh();
		form = setTitle(form, "Mine");
		form = setValue(form, "example:category", [], "mine");
		server.interfere("Theirs");
		const next = rebase(form, server.overview());
		expect([next.title, next.base.title, next.base.revision]).toEqual(["Mine", "Theirs", 61]);
		expect(next.moved).toEqual([TITLE]);
		expect(row(next, "category").value).toBe("mine");
		expect(reset(next, TITLE).moved).toEqual([]);
	});

	test("shows a newer state where nothing was edited", () => {
		const { server, form } = fresh();
		server.interfere("Theirs");
		const next = rebase(form, server.overview());
		expect([next.moved, dirty(next)]).toEqual([[], false]);
	});

	test("is done with edits that were written, and keeps later ones", () => {
		let { server, form } = fresh();
		form = setJson(form, "example:match", '{ "map": "keep" }');
		const sent = form;
		server.propose(draft(sent)!);
		server.confirm();
		form = setTitle(form, "Typed while waiting");
		const next = rebase(form, server.overview(), sent);
		expect(draft(next)).toEqual({ revision: 61, title: "Typed while waiting" });
		expect(next.moved).toEqual([]);
	});

	test("takes an earlier revision without touching what cannot be read", () => {
		const { server, form } = fresh();
		const oldest = server.history(2).revisions[0]!;
		const taken = take(form, { ...oldest, unreadable: ["example:seed"], description: "Then" });
		expect(draft(taken)).toEqual({
			revision: 60,
			title: "Final, draft 1",
			description: "Then",
			set: { "example:category": '"scrim"' },
			remove: ["example:ranked", "example:match", "example:notes", "replay:markers"]
		});
		expect(row(taken, "seed").changed).toBeFalse();
		expect(taken.moved).not.toContain(DESCRIPTION);
	});

	test("knows what the relay would not pass", () => {
		expect(tooLarge({ revision: 0, description: "x".repeat(70_000) })).toBeTrue();
		expect(tooLarge({ revision: 0, title: "short" })).toBeFalse();
	});
});
