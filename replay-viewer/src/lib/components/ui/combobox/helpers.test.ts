import { expect, test } from "bun:test";
import { computePlacement, picked, selectedValues, shouldDismiss, targetIndex, without } from "./helpers.ts";

test("reads a value as a list", () => {
	expect(selectedValues(undefined)).toEqual([]);
	expect(selectedValues("a")).toEqual(["a"]);
	expect(selectedValues(["a", "b"])).toEqual(["a", "b"]);
});

test("picks one option and takes it back when allowed", () => {
	expect(picked("single", undefined, "a", true, [])).toEqual({ value: "a" });
	expect(picked("single", "a", "a", true, [])).toEqual({ value: undefined });
	expect(picked("single", "a", "a", false, [])).toBeUndefined();
});

test("keeps several values in the order they were chosen, also when their items are filtered away", () => {
	expect(picked("multiple", ["c"], "a", false, ["c"])).toEqual({ value: ["c", "a"] });
	expect(picked("multiple", ["c", "a"], "c", false, ["c", "a"])).toEqual({ value: ["a"] });
	expect(without(["c", "a"], "c")).toEqual(["a"]);
});

test("moves the highlight and wraps only with loop", () => {
	expect(targetIndex("ArrowDown", -1, 3, false)).toBe(0);
	expect(targetIndex("ArrowDown", 2, 3, false)).toBe(2);
	expect(targetIndex("ArrowDown", 2, 3, true)).toBe(0);
	expect(targetIndex("ArrowUp", 0, 0, true)).toBeUndefined();
});

test("places the list under its anchor and flips it when there is no room", () => {
	const options = {
		side: "bottom",
		sideOffset: 4,
		align: "start",
		alignOffset: 0,
		avoidCollisions: true,
		collisionPadding: 0,
		arrowPadding: 0,
		sticky: "partial",
		arrow: { width: 0, height: 0 }
	} as const;
	const view = { x: 0, y: 0, width: 400, height: 400 };
	const size = { width: 200, height: 120 };
	expect(computePlacement({ x: 10, y: 20, width: 200, height: 30 }, size, view, options)).toMatchObject({
		x: 10,
		y: 54,
		side: "bottom"
	});
	expect(computePlacement({ x: 10, y: 350, width: 200, height: 30 }, size, view, options).side).toBe("top");
});

test("leaves a deferred event to the layer around the list", () => {
	expect(shouldDismiss("close", true)).toBe(true);
	expect(shouldDismiss("defer-otherwise-close", true)).toBe(false);
	expect(shouldDismiss("ignore", false)).toBe(false);
});
