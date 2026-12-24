// A metadata editor of a made-up replay, for the tests and `bun run demo`. It
// follows the server's rules: one open proposal, nothing written before the
// confirmation, a conflict when the metadata moved on.
import type {
	Draft,
	EditorField,
	EditorOverview,
	EditorRequest,
	EditorResponse,
	HistoryPage,
	HistoryRevision,
	Proposal,
	Resolution,
	ValueShape
} from "../src/lib/generated/editor";

export const SAMPLE_REPLAY = "5b1e7c9a-0000-4000-8000-000000000042";
const PAGE = 50;

const text = { kind: "text", format: "plain" } as const;
const uuid = { kind: "text", format: "uuid" } as const;
const integer = { kind: "integer" } as const;
const duration = { kind: "text", format: "duration" } as const;
const side = { kind: "choice", values: ["RED", "BLUE"] };
const property = (name: string, type: ValueShape, required = true) => ({ name, type, required });

/** A tree of every kind of shape, as a plugin might record a match. */
const SUMMARY: ValueShape = {
	kind: "object",
	id: 0,
	name: "MatchSummary",
	properties: [
		property("map", text),
		property(
			"teams",
			{
				kind: "map",
				keys: { ...side, kind: "choice" },
				values: {
					kind: "object",
					id: 1,
					name: "Team",
					properties: [property("name", text), property("members", { kind: "list", unique: true, items: uuid }, false)]
				}
			},
			false
		),
		property(
			"rounds",
			{
				kind: "list",
				unique: false,
				items: {
					kind: "object",
					id: 2,
					name: "Round",
					properties: [property("number", integer), property("winner", { ...side, kind: "choice" })]
				}
			},
			false
		),
		property(
			"highlights",
			{
				kind: "list",
				unique: false,
				items: {
					kind: "union",
					id: 3,
					name: "Highlight",
					discriminator: "type",
					variants: [
						{
							name: "clutch",
							type: {
								kind: "object",
								id: 4,
								name: "Clutch",
								properties: [property("player", uuid), property("against", integer)]
							}
						},
						{
							name: "ace",
							type: { kind: "object", id: 5, name: "Ace", properties: [property("player", uuid)] }
						}
					]
				}
			},
			false
		),
		property("overtime", duration, false)
	]
};

/** The markers of a replay as the server describes them: one union, the kinds its variants. */
const MARKER: ValueShape = {
	kind: "union",
	id: 10,
	name: "Marker",
	discriminator: "type",
	variants: [
		{
			name: "replay:plain",
			type: {
				kind: "object",
				id: 11,
				name: "replay:plain",
				properties: [property("at", duration), property("style", text, false)]
			}
		},
		{
			name: "my_plugin:kill",
			type: {
				kind: "object",
				id: 12,
				name: "my_plugin:kill",
				properties: [
					property("at", duration),
					property("style", text, false),
					property("killer", uuid),
					property("victim", uuid),
					property("weapon", text)
				]
			}
		},
		{
			name: "my_plugin:goal",
			type: {
				kind: "object",
				id: 13,
				name: "my_plugin:goal",
				properties: [property("at", duration), property("style", text, false), property("team", { ...side, kind: "choice" })]
			}
		}
	]
};

const ALICE = "0b9f3c1e-8a2d-4f7b-9c10-2e5d7a41b6f2";
const BOB = "7c2d9e40-1b3a-4c6e-8f55-9a0b1c2d3e4f";

const FIELDS: EditorField[] = [
	{ key: "example:category", type: text, value: '"tournament"' },
	{ key: "example:seed", type: integer, value: "9007199254740993" },
	{ key: "example:ranked", type: { kind: "boolean" }, value: "true" },
	{ key: "example:mode", type: { kind: "choice", values: ["SOLO", "TEAMS"] } },
	{
		key: "example:match",
		type: SUMMARY,
		value:
			'{"map":"castle","teams":{"RED":{"name":"Red","members":["0b9f3c1e-8a2d-4f7b-9c10-2e5d7a41b6f2"]}},' +
			'"rounds":[{"number":1,"winner":"RED"},{"number":2,"winner":"BLUE"}],' +
			'"highlights":[{"type":"clutch","player":"0b9f3c1e-8a2d-4f7b-9c10-2e5d7a41b6f2","against":3}],"overtime":"PT30S"}'
	},
	{ key: "example:notes", type: { kind: "any" }, value: '{"referee":"Alex"}' },
	{
		key: "replay:markers",
		type: { kind: "list", unique: false, items: MARKER },
		value: JSON.stringify([
			{ at: "PT6S", type: "replay:plain" },
			{ at: "PT27.5S", type: "my_plugin:kill", style: "<red>", killer: ALICE, victim: BOB, weapon: "bow" },
			{ at: "PT45S", type: "my_plugin:goal", style: "<gradient:gold:red>", team: "BLUE" },
			{ at: "PT1M1.2S", type: "my_plugin:kill", style: "<#55e0e0>", killer: BOB, victim: ALICE, weapon: "axe" },
			{ at: "PT1M20S", type: "gone_plugin:thing", score: 7 }
		])
	}
];

export function sampleEditor(revisions = 60) {
	const current: EditorOverview = {
		replayId: SAMPLE_REPLAY,
		title: "Final, round 3",
		description: "Recorded on the tournament server.\nTwo teams of four.",
		revision: revisions,
		fields: structuredClone(FIELDS)
	};
	const history: HistoryRevision[] = [];
	for (let revision = 0; revision <= revisions; revision++) {
		history.push({
			revision,
			timestamp: new Date(Date.UTC(2026, 10, 1, 12, revision)).toISOString(),
			operation: revision === 0 ? "RECORDED" : "SET",
			title: revision === revisions ? current.title : revision === 0 ? "Round 7" : `Final, draft ${revision}`,
			description: current.description,
			values: revision === revisions ? values(current) : { "example:category": '"scrim"' },
			unreadable: revision === 1 ? ["old:referee"] : []
		});
	}

	let pending: { proposal: Proposal; draft: Draft } | undefined;
	const outcomes = new Map<string, { resolution?: Resolution; waiting: ((resolution: Resolution) => void)[] }>();
	let codes = 0;

	function values(overview: EditorOverview): Record<string, string> {
		return Object.fromEntries(
			overview.fields.flatMap((field) => (field.value === undefined ? [] : [[field.key, field.value]]))
		);
	}

	function resolve(code: string, resolution: Resolution) {
		const outcome = outcomes.get(code)!;
		outcome.resolution = resolution;
		outcome.waiting.splice(0).forEach((tell) => tell(resolution));
	}

	function write(change: (overview: EditorOverview) => void) {
		change(current);
		current.revision++;
		history.push({
			revision: current.revision,
			timestamp: new Date().toISOString(),
			operation: "SET",
			title: current.title,
			description: current.description,
			values: values(current),
			unreadable: []
		});
	}

	const editor = {
		overview: (): EditorOverview => structuredClone(current),

		history(before?: number): HistoryPage {
			const older = history.filter((entry) => before === undefined || entry.revision < before).reverse();
			const page = older.slice(0, PAGE);
			return { revisions: structuredClone(page), ...(older.length > PAGE ? { next: page.at(-1)!.revision } : {}) };
		},

		propose(draft: Draft): Proposal {
			if (draft.revision !== current.revision) throw new Error("the metadata changed since it was read; load it again");
			const changes: Proposal["changes"] = [];
			if (draft.title !== undefined) changes.push({ field: "title", before: current.title, after: draft.title });
			if (draft.description !== undefined)
				changes.push({ field: "description", before: current.description, after: draft.description });
			for (const field of current.fields) {
				const after = draft.set?.[field.key];
				const before = field.value === undefined ? {} : { before: field.value };
				if (after !== undefined)
					changes.push({
						field: field.key,
						...before,
						after: JSON.stringify(JSON.parse(after)) === after ? after : after.trim()
					});
				else if (draft.remove?.includes(field.key)) changes.push({ field: field.key, ...before });
			}
			if (!changes.length) throw new Error("nothing would change");
			const proposal = { code: `DEMO${String(++codes).padStart(4, "2")}`, baseRevision: current.revision, changes };
			const replaced = pending?.proposal.code;
			pending = { proposal, draft };
			outcomes.set(proposal.code, { waiting: [] });
			if (replaced) resolve(replaced, { outcome: "REPLACED" });
			return proposal;
		},

		outcome(code: string): Promise<Resolution> {
			const outcome = outcomes.get(code);
			if (!outcome) return Promise.reject(new Error("unknown code"));
			return outcome.resolution ? Promise.resolve(outcome.resolution) : new Promise((tell) => outcome.waiting.push(tell));
		},

		/** The open proposal's code. */
		pending: () => pending?.proposal.code,

		/** What `/replay edit confirm` does. */
		confirm() {
			if (!pending) return;
			const { proposal, draft } = pending;
			pending = undefined;
			if (proposal.baseRevision !== current.revision) return resolve(proposal.code, { outcome: "CONFLICT" });
			write((overview) => {
				overview.title = draft.title ?? overview.title;
				overview.description = draft.description ?? overview.description;
				for (const field of overview.fields) {
					if (draft.set?.[field.key] !== undefined) field.value = draft.set[field.key];
					if (draft.remove?.includes(field.key)) delete field.value;
				}
			});
			resolve(proposal.code, { outcome: "APPLIED", revision: current.revision });
		},

		discard() {
			if (!pending) return;
			const { code } = pending.proposal;
			pending = undefined;
			resolve(code, { outcome: "DISCARDED" });
		},

		/** Someone else changes the title meanwhile. */
		interfere(title = "Changed on the server") {
			write((overview) => (overview.title = title));
		},

		/** Answers a request of the protocol. */
		answer(request: EditorRequest): EditorResponse | Promise<EditorResponse> {
			const number = request.request;
			const refused = (error: unknown): EditorResponse => ({
				type: "error",
				request: number,
				message: (error as Error).message
			});
			try {
				switch (request.type) {
					case "overview":
						return { type: "overview", request: number, overview: editor.overview() };
					case "history":
						return { type: "history", request: number, history: editor.history(request.before) };
					case "propose":
						return { type: "proposal", request: number, proposal: editor.propose(request.draft) };
					case "await":
						return editor
							.outcome(request.code)
							.then((resolution): EditorResponse => ({ type: "resolved", request: number, resolution }), refused);
				}
			} catch (error) {
				return refused(error);
			}
		}
	};
	return editor;
}
