import { expect, test } from "bun:test";
import { isPressed, tabStop, targetIndex, toggled } from "./helpers.ts";

const order = ["a", "b", "c"];

test("knows the pressed items of both kinds of value", () => {
	expect(isPressed("a", "a")).toBe(true);
	expect(isPressed(["a", "b"], "b")).toBe(true);
	expect(isPressed(undefined, "a")).toBe(false);
});

test("presses one item at a time and releases it again", () => {
	expect(toggled("single", undefined, "a", false, order)).toEqual({ value: "a" });
	expect(toggled("single", "a", "b", false, order)).toEqual({ value: "b" });
	expect(toggled("single", "a", "a", false, order)).toEqual({ value: undefined });
	expect(toggled("single", "a", "a", true, order)).toBeNull();
});

test("keeps several items in the order of the group", () => {
	expect(toggled("multiple", ["c"], "a", false, order)).toEqual({ value: ["a", "c"] });
	expect(toggled("multiple", ["a", "c"], "a", false, order)).toEqual({ value: ["c"] });
	expect(toggled("multiple", ["gone"], "b", false, order)).toEqual({ value: ["b", "gone"] });
});

test("does not release the last item when a selection is required", () => {
	expect(toggled("multiple", ["a"], "a", true, order)).toBeNull();
	expect(toggled("multiple", ["a", "b"], "a", true, order)).toEqual({ value: ["b"] });
});

test("picks the tab stop among the enabled items", () => {
	const items = [
		{ value: "a", disabled: false },
		{ value: "b", disabled: false },
		{ value: "c", disabled: true }
	];
	expect(tabStop(items, undefined, undefined)).toBe("a");
	expect(tabStop(items, undefined, "b")).toBe("b");
	expect(tabStop(items, "a", "b")).toBe("a");
	expect(tabStop(items, "c", "c")).toBe("a");
	expect(tabStop([], undefined, "a")).toBeUndefined();
});

test("moves along the orientation only", () => {
	expect(targetIndex("ArrowRight", "horizontal", false, 0, 3, true)).toBe(1);
	expect(targetIndex("ArrowDown", "horizontal", false, 0, 3, true)).toBeNull();
	expect(targetIndex("ArrowDown", "vertical", false, 0, 3, true)).toBe(1);
	expect(targetIndex("ArrowRight", "vertical", false, 0, 3, true)).toBeNull();
	expect(targetIndex("ArrowLeft", "horizontal", true, 0, 3, true)).toBe(1);
});

test("loops at the ends or stays there", () => {
	expect(targetIndex("ArrowLeft", "horizontal", false, 0, 3, true)).toBe(2);
	expect(targetIndex("ArrowLeft", "horizontal", false, 0, 3, false)).toBe(0);
	expect(targetIndex("ArrowRight", "horizontal", false, 2, 3, false)).toBe(2);
	expect(targetIndex("Home", "vertical", false, 2, 3, false)).toBe(0);
	expect(targetIndex("End", "horizontal", false, 0, 3, false)).toBe(2);
	expect(targetIndex("End", "horizontal", false, 0, 0, true)).toBeNull();
});
