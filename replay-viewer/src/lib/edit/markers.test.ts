import { describe, expect, test } from "bun:test";
import { rows, newForm } from "./form";
import { clock, colour, DEFAULT_COLOUR, duration, isMarkerList, kinds, markers, seconds } from "./markers";
import { sampleEditor } from "../../../testing/sample-editor";
import { setValue } from "./form";
import { parse } from "./value";

const row = () => {
	const form = newForm(sampleEditor().overview());
	return { form, row: rows(form).find((entry) => entry.key === "replay:markers")! };
};

describe("time", () => {
	test("reads ISO durations", () => {
		expect(seconds("PT45S")).toBe(45);
		expect(seconds("PT1M1.2S")).toBeCloseTo(61.2);
		expect(seconds("PT1H2M3S")).toBe(3723);
		expect(seconds("PT0S")).toBe(0);
		expect(seconds("45")).toBeUndefined();
		expect(seconds("P")).toBeUndefined();
	});

	test("writes seconds in milliseconds and reads them back", () => {
		expect(duration(45)).toBe("PT45S");
		expect(duration(61.2)).toBe("PT61.2S");
		expect(duration(0)).toBe("PT0S");
		expect(duration(-3)).toBe("PT0S");
		expect(seconds(duration(61.234))).toBeCloseTo(61.234);
	});

	test("shows minutes, seconds and milliseconds", () => {
		expect(clock(45)).toBe("0:45.000");
		expect(clock(61.2)).toBe("1:01.200");
		expect(clock(3723.25)).toBe("1:02:03.250");
	});
});

describe("colour", () => {
	test("is the default without a style", () => {
		expect(colour(undefined)).toBe(DEFAULT_COLOUR);
		expect(colour("")).toBe(DEFAULT_COLOUR);
	});
	test("reads named, hex and color: tags", () => {
		expect(colour("<red>")).toBe("#ff5555");
		expect(colour("<#55E0E0>".toLowerCase())).toBe("#55e0e0");
		expect(colour("<color:gold>")).toBe("#ffaa00");
		expect(colour("<bold><green>")).toBe("#55ff55");
	});
	test("takes the first colour of a gradient and a transition", () => {
		expect(colour("<gradient:gold:red>")).toBe("#ffaa00");
		expect(colour("<gradient:#112233:red>")).toBe("#112233");
		expect(colour("<transition:aqua:blue:0.5>")).toBe("#55ffff");
	});
	test("gives the default for tags it cannot read", () => {
		expect(colour("<bold>")).toBe(DEFAULT_COLOUR);
		expect(colour("<click:run_command:/stop>")).toBe(DEFAULT_COLOUR);
		expect(colour("<red")).toBe(DEFAULT_COLOUR);
	});
});

describe("the marker list", () => {
	test("is recognised by its key and a union with a type", () => {
		expect(isMarkerList(row().row)).toBe(true);
		const other = rows(row().form).find((entry) => entry.key === "example:match")!;
		expect(isMarkerList(other)).toBe(false);
	});

	test("offers the registered kinds", () => {
		expect(kinds(row().row)).toEqual(["replay:plain", "my_plugin:kill", "my_plugin:goal"]);
	});

	test("lists the markers with time, kind, style and data", () => {
		const list = markers(row().row);
		expect(list).toHaveLength(5);
		expect(list[1]).toMatchObject({ index: 1, at: 27.5, kind: "my_plugin:kill", style: "<red>" });
		expect(list[1]!.detail).toContain("weapon: bow");
		expect(list[0]).toMatchObject({ kind: "replay:plain", style: undefined, detail: "" });
		expect(list[4]).toMatchObject({ kind: "gone_plugin:thing", detail: "score: 7" });
	});

	test("takes up a move of one marker", () => {
		const { form } = row();
		const moved = setValue(form, "replay:markers", [2, "at"], "PT50S");
		const list = markers(rows(moved).find((entry) => entry.key === "replay:markers")!);
		expect(list[2]!.at).toBe(50);
		expect(rows(moved).find((entry) => entry.key === "replay:markers")!.changed).toBe(true);
	});

	test("takes a marker away, and takes one up", () => {
		const { form } = row();
		const fewer = setValue(form, "replay:markers", [0], undefined);
		expect(markers(rows(fewer).find((entry) => entry.key === "replay:markers")!)).toHaveLength(4);
		const more = setValue(form, "replay:markers", [5], parse('{"type":"replay:plain","at":"PT1S"}'));
		expect(markers(rows(more).find((entry) => entry.key === "replay:markers")!)).toHaveLength(6);
	});

	test("keeps the list editable by marker when a kind is not registered", () => {
		const { row: held } = row();
		expect(held.jsonOnly).toBeFalse();
		expect(held.problems).toEqual([]);
	});

	test("checks the fields of the registered kinds only", () => {
		const { form } = row();
		const wrong = setValue(form, "replay:markers", [1, "at"], "soon");
		const unknown = setValue(wrong, "replay:markers", [4, "score"], parse("8"));
		const found = rows(unknown).find((entry) => entry.key === "replay:markers")!;
		expect(found.problems.map((entry) => entry.path)).toEqual([[1, "at"]]);
	});

	test("turns to JSON when a marker has no kind", () => {
		const { form } = row();
		const broken = setValue(form, "replay:markers", [0], parse('{"at":"PT1S"}'));
		expect(rows(broken).find((entry) => entry.key === "replay:markers")!.jsonOnly).toBeTrue();
	});
});
