import { expect, test } from "bun:test";
import { defaultRange, indexAt, layout, nearEnd, offsetFor, visibleRange } from "./helpers.ts";

const fixed = (size: number) => () => size;

test("places items one after another with a gap and padding", () => {
	const placed = layout(3, fixed(10), 2, 5, 7);
	expect(placed.starts).toEqual([5, 17, 29]);
	expect(placed.total).toBe(5 + 10 + 2 + 10 + 2 + 10 + 7);
});

test("an empty list is only its padding", () => {
	expect(layout(0, fixed(10), 4, 3, 5).total).toBe(8);
	expect(visibleRange(layout(0, fixed(10)), 0, 100)).toEqual([-1, -1]);
	expect(indexAt(layout(0, fixed(10)), 0)).toBe(-1);
});

test("finds the items in view for fixed and for mixed sizes", () => {
	const placed = layout(100, fixed(10));
	expect(visibleRange(placed, 0, 25)).toEqual([0, 2]);
	expect(visibleRange(placed, 95, 25)).toEqual([9, 11]);
	expect(visibleRange(placed, 990, 50)).toEqual([99, 99]);
	const mixed = layout(5, (index) => (index === 1 ? 100 : 10));
	expect(visibleRange(mixed, 20, 30)).toEqual([1, 1]);
	expect(visibleRange(mixed, 105, 30)).toEqual([1, 4]);
});

test("an item that only touches the edge is not in view", () => {
	const placed = layout(10, fixed(10));
	expect(visibleRange(placed, 10, 10)).toEqual([1, 1]);
});

test("adds the overscan and stays inside the list", () => {
	expect(defaultRange({ first: 5, last: 8, overscan: 2, count: 100 })).toEqual([3, 4, 5, 6, 7, 8, 9, 10]);
	expect(defaultRange({ first: 0, last: 1, overscan: 3, count: 4 })).toEqual([0, 1, 2, 3]);
	expect(defaultRange({ first: -1, last: -1, overscan: 3, count: 0 })).toEqual([]);
});

test("scrolls only as far as needed, or to the chosen edge", () => {
	const placed = layout(100, fixed(10));
	expect(offsetFor(placed, 4, 50, 0)).toBe(0);
	expect(offsetFor(placed, 20, 50, 0)).toBe(160);
	expect(offsetFor(placed, 2, 50, 100)).toBe(20);
	expect(offsetFor(placed, 20, 50, 0, "start")).toBe(200);
	expect(offsetFor(placed, 20, 50, 0, "end")).toBe(160);
	expect(offsetFor(placed, 20, 50, 0, "center")).toBe(180);
	expect(offsetFor(placed, 99, 50, 0, "start")).toBe(950);
	expect(offsetFor(placed, 200, 50, 7)).toBe(7);
});

test("reaches the end within the threshold", () => {
	expect(nearEnd(93, 100, 6)).toBe(true);
	expect(nearEnd(92, 100, 6)).toBe(false);
	expect(nearEnd(-1, 0, 6)).toBe(false);
});
