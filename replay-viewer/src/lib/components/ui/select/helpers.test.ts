import { expect, test } from "bun:test";
import {
	computePlacement,
	picked,
	selectedValues,
	shouldDismiss,
	targetIndex,
	typeaheadIndex,
	type PlacementOptions
} from "./helpers.ts";

test("reads a value as a list", () => {
	expect(selectedValues(undefined)).toEqual([]);
	expect(selectedValues("")).toEqual([]);
	expect(selectedValues("a")).toEqual(["a"]);
	expect(selectedValues(["a", "b"])).toEqual(["a", "b"]);
});

test("picks one option, and clears it only when allowed", () => {
	expect(picked("single", undefined, "a", false, [])).toEqual({ value: "a" });
	expect(picked("single", "a", "a", false, [])).toBeUndefined();
	expect(picked("single", "a", "a", true, [])).toEqual({ value: undefined });
});

test("toggles several options and keeps their order", () => {
	const order = ["a", "b", "c"];
	expect(picked("multiple", ["c"], "a", false, order)).toEqual({ value: ["a", "c"] });
	expect(picked("multiple", ["a", "c"], "a", false, order)).toEqual({ value: ["c"] });
	expect(picked("multiple", ["unknown"], "b", false, order)).toEqual({ value: ["b", "unknown"] });
});

test("moves the highlight", () => {
	expect(targetIndex("ArrowDown", -1, 3, false)).toBe(0);
	expect(targetIndex("ArrowUp", -1, 3, false)).toBe(2);
	expect(targetIndex("ArrowDown", 2, 3, false)).toBe(2);
	expect(targetIndex("ArrowDown", 2, 3, true)).toBe(0);
	expect(targetIndex("ArrowUp", 0, 3, true)).toBe(2);
	expect(targetIndex("Home", 2, 3, false)).toBe(0);
	expect(targetIndex("End", 0, 3, false)).toBe(2);
	expect(targetIndex("a", 0, 3, false)).toBeUndefined();
	expect(targetIndex("ArrowDown", 0, 0, true)).toBeUndefined();
});

test("jumps by typing", () => {
	const texts = ["Global", "World", "world nether", "State"];
	expect(typeaheadIndex(texts, "w", -1)).toBe(1);
	expect(typeaheadIndex(texts, "w", 1)).toBe(2);
	expect(typeaheadIndex(texts, "ww", 2)).toBe(1);
	expect(typeaheadIndex(texts, "world n", 1)).toBe(2);
	expect(typeaheadIndex(texts, "wo", 1)).toBe(1);
	expect(typeaheadIndex(texts, "x", 0)).toBeUndefined();
});

const boundary = { x: 0, y: 0, width: 400, height: 300 };
const anchor = { x: 100, y: 40, width: 100, height: 30 };
const options: PlacementOptions = {
	side: "bottom",
	sideOffset: 4,
	align: "start",
	alignOffset: 0,
	avoidCollisions: true,
	collisionPadding: 0,
	arrowPadding: 0,
	sticky: "partial",
	arrow: { width: 0, height: 0 }
};

test("places the list below the start of the trigger", () => {
	const placed = computePlacement(anchor, { width: 150, height: 100 }, boundary, options);
	expect(placed).toMatchObject({ x: 100, y: 74, side: "bottom", availableHeight: 226 });
});

test("flips up, and cuts a list that fits neither side", () => {
	const low = { ...anchor, y: 220 };
	expect(computePlacement(low, { width: 150, height: 100 }, boundary, options)).toMatchObject({ side: "top", y: 116 });
	const middle = { ...anchor, y: 120 };
	expect(computePlacement(middle, { width: 150, height: 500 }, boundary, options)).toMatchObject({
		side: "bottom",
		y: 154,
		availableHeight: 146
	});
	const lower = { ...anchor, y: 180 };
	expect(computePlacement(lower, { width: 150, height: 500 }, boundary, options)).toMatchObject({ side: "top", y: 0 });
});

test("shifts inside the boundary", () => {
	const right = { ...anchor, x: 350 };
	expect(computePlacement(right, { width: 150, height: 100 }, boundary, options).x).toBe(250);
});

test("dismisses by behavior", () => {
	expect(shouldDismiss("close", true)).toBe(true);
	expect(shouldDismiss("ignore", false)).toBe(false);
	expect(shouldDismiss("defer-otherwise-close", true)).toBe(false);
});
