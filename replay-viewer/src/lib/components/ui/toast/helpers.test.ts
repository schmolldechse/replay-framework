import { describe, expect, test } from "bun:test";
import {
	addToast,
	effectiveDuration,
	placeByAnchor,
	promiseMessage,
	stackLayout,
	swipeOffset,
	updateToast
} from "./helpers.ts";
import type { ToastRecord } from "./types.ts";

const one = (options: Partial<ToastRecord> = {}) => addToast([], { title: "Saved", ...options }, "a")[0]!;

describe("the list of toasts", () => {
	test("fills in the defaults", () => {
		expect(one()).toMatchObject({ id: "a", variant: "neutral", priority: "normal", dismissible: true, revision: 0 });
	});

	test("an existing id updates that toast", () => {
		const list = addToast(addToast([], { title: "One" }, "a"), { title: "Two" }, "a");
		expect(list).toHaveLength(1);
		expect(list[0]).toMatchObject({ title: "Two", revision: 1 });
	});

	test("an update keeps what it does not name and brings a leaving toast back", () => {
		const list = [{ ...one({ variant: "success", description: "now" }), ending: true }];
		expect(updateToast(list, "a", { title: "Kept" })![0]).toMatchObject({
			variant: "success",
			description: "now",
			ending: false
		});
		expect(updateToast(list, "b", {})).toBeUndefined();
	});

	test("rejects an empty title and a short duration", () => {
		expect(() => one({ title: " " })).toThrow("title");
		expect(() => one({ duration: 100 })).toThrow("5000");
		expect(() => one({ action: { label: "", onAction() {} } })).toThrow("label");
	});

	test("takes a title or options for a promise state", () => {
		expect(promiseMessage("Saved", 1)).toEqual({ title: "Saved" });
		expect(promiseMessage((count: number) => ({ title: `${count} saved` }), 2)).toEqual({ title: "2 saved" });
	});
});

describe("effectiveDuration", () => {
	test("errors and loading toasts stay unless told otherwise", () => {
		expect(effectiveDuration(one(), 5000)).toBe(5000);
		expect(effectiveDuration(one({ variant: "error" }), 5000)).toBeNull();
		expect(effectiveDuration(one({ variant: "loading" }), 5000)).toBeNull();
		expect(effectiveDuration(one({ variant: "error", duration: 8000 }), 5000)).toBe(8000);
		expect(effectiveDuration(one({ duration: null }), 5000)).toBeNull();
	});
});

describe("stackLayout", () => {
	const record = (id: string, ending = false) => ({ ...addToast([], { title: id }, id)[0]!, ending });
	const heights = { a: 50, b: 60, c: 70, d: 40 };

	test("stacks from the newest and limits the rest", () => {
		const { entries, height } = stackLayout([record("a"), record("b"), record("c")], heights, 2, 8);
		expect(entries.get("a")).toEqual({ index: 0, offset: 0, limited: false });
		expect(entries.get("b")).toEqual({ index: 1, offset: 58, limited: false });
		expect(entries.get("c")).toEqual({ index: 2, offset: 126, limited: true });
		expect(height).toBe(118);
	});

	test("a leaving toast takes no place", () => {
		const { entries, height } = stackLayout([record("a", true), record("b")], heights, 3, 8);
		expect(entries.get("b")).toEqual({ index: 0, offset: 0, limited: false });
		expect(height).toBe(60);
	});
});

describe("swipeOffset", () => {
	test("follows the strongest allowed direction", () => {
		expect(swipeOffset(30, 10, ["down", "right"])).toEqual({ x: 30, y: 0, direction: "right" });
		expect(swipeOffset(5, 40, ["down", "right"])).toEqual({ x: 0, y: 40, direction: "down" });
	});

	test("ignores a drag the other way", () => {
		expect(swipeOffset(-30, -10, ["down", "right"])).toEqual({ x: 0, y: 0, direction: undefined });
	});
});

describe("placeByAnchor", () => {
	const viewport = { width: 800, height: 600 };
	const size = { width: 200, height: 80 };
	const options = { side: "top", align: "center", sideOffset: 8, collisionPadding: 8 } as const;

	test("sits centered above the element", () => {
		const placement = placeByAnchor({ x: 300, y: 300, width: 100, height: 40 }, size, viewport, options);
		expect(placement).toEqual({ x: 250, y: 212, side: "top", arrow: 100 });
	});

	test("flips and stays inside, with the arrow on the element", () => {
		const placement = placeByAnchor({ x: 0, y: 10, width: 40, height: 20 }, size, viewport, options);
		expect(placement).toEqual({ x: 8, y: 38, side: "bottom", arrow: 12 });
	});

	test("goes above or below when neither side has room", () => {
		const placement = placeByAnchor(
			{ x: 100, y: 300, width: 120, height: 40 },
			size,
			{ width: 320, height: 600 },
			{ ...options, side: "left" }
		);
		expect(placement.side).toBe("top");
	});
});
