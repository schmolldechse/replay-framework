import { expect, test } from "bun:test";
import { keyValue, moved, nearest, offset, percent, snap, ticks, valueAt } from "./helpers.ts";

const scale = { min: 0, max: 100, step: 10 };

test("snaps to steps and keeps the ends reachable", () => {
	expect(snap(14, scale)).toBe(10);
	expect(snap(-5, scale)).toBe(0);
	expect(snap(100, { min: 0, max: 100, step: 30 })).toBe(100);
	expect(snap(0.34, { min: 0, max: 1, step: 0.1 })).toBe(0.3);
	expect(snap(40, { min: 0, max: 100, step: [0, 25, 75, 100] })).toBe(25);
});

test("lists ticks, but no solid bar of them", () => {
	expect(ticks({ min: 0, max: 1, step: 0.25 })).toEqual([0, 0.25, 0.5, 0.75, 1]);
	expect(ticks({ min: 0, max: 100, step: [75, 25, 500] })).toEqual([25, 75]);
	expect(ticks({ min: 0, max: 1_000_000, step: 1 })).toEqual([]);
});

test("moves a value with the keys, mirrored from right to left", () => {
	expect(keyValue("ArrowRight", 50, scale, false)).toBe(60);
	expect(keyValue("ArrowRight", 50, scale, true)).toBe(40);
	expect(keyValue("ArrowUp", 50, scale, true)).toBe(60);
	expect(keyValue("PageDown", 50, scale, false)).toBe(0);
	expect(keyValue("End", 50, scale, false)).toBe(100);
	expect(keyValue("ArrowRight", 25, { min: 0, max: 100, step: [0, 25, 75] }, false)).toBe(75);
	expect(keyValue("a", 50, scale, false)).toBeUndefined();
});

test("keeps several values in order when asked to", () => {
	expect(moved([10, 50], 0, 80, true)).toEqual({ values: [50, 80], index: 1 });
	expect(moved([10, 50], 0, 80, false)).toEqual({ values: [80, 50], index: 0 });
});

test("picks up the nearest thumb, and from two on one spot the one that can move there", () => {
	expect(nearest([10, 90], 30)).toBe(0);
	expect(nearest([50, 50], 70)).toBe(1);
	expect(nearest([50, 50], 30)).toBe(0);
});

test("places and reads positions along the track", () => {
	expect(percent(25, scale)).toBe(25);
	expect(offset(25, false, undefined)).toBe("25%");
	expect(offset(25, true, undefined)).toBe("calc(25% + 0.25 * var(--slider-thumb-size))");
	expect(offset(50, true, 10)).toBe("50%");
	expect(valueAt(103, 206, 3, scale)).toBe(50);
	expect(valueAt(-20, 206, 3, scale)).toBe(0);
});
