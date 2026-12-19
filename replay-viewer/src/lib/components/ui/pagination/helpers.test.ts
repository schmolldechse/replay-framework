import { describe, expect, test } from "bun:test";
import {
	clampPage,
	pageAt,
	pageCountOf,
	paginationItems,
	playheadTarget,
	rangeOf,
	trackFill,
	triggerTarget
} from "./helpers.ts";

const shown = (pageCount: number, page: number, siblings = 1, boundary = 1) =>
	paginationItems(pageCount, page, siblings, boundary)
		.map((item) => (item.type === "page" ? item.value : "…"))
		.join(" ");

describe("pages", () => {
	test("counts and clamps", () => {
		expect(pageCountOf(480, 20)).toBe(24);
		expect(pageCountOf(481, 20)).toBe(25);
		expect(pageCountOf(0, 20)).toBe(0);
		expect(clampPage(99, 24)).toBe(24);
		expect(clampPage(-1, 24)).toBe(1);
		expect(clampPage(Number.NaN, 24)).toBe(1);
		expect(clampPage(3, 0)).toBe(0);
	});

	test("rejects impossible numbers", () => {
		expect(() => pageCountOf(-1, 20)).toThrow("count");
		expect(() => pageCountOf(10, 0)).toThrow("perPage");
		expect(() => paginationItems(10, 1, -1, 1)).toThrow("siblingCount");
	});

	test("shows gaps around the current page", () => {
		expect(shown(24, 1)).toBe("1 2 3 4 5 … 24");
		expect(shown(24, 4)).toBe("1 2 3 4 5 … 24");
		expect(shown(24, 5)).toBe("1 … 4 5 6 … 24");
		expect(shown(24, 20)).toBe("1 … 19 20 21 … 24");
		expect(shown(24, 21)).toBe("1 … 20 21 22 23 24");
		expect(shown(7, 4)).toBe("1 2 3 4 5 6 7");
		expect(shown(0, 0)).toBe("");
	});

	test("always shows as many items", () => {
		for (const [siblings, boundary] of [
			[0, 0],
			[0, 1],
			[1, 1],
			[2, 2]
		] as const) {
			for (let page = 1; page <= 40; page++) {
				const items = paginationItems(40, page, siblings, boundary);
				expect(items).toHaveLength(2 * boundary + 2 * siblings + 3);
				expect(new Set(items.map((item) => item.key)).size).toBe(items.length);
				expect(items.some((item) => item.type === "page" && item.value === page)).toBeTrue();
			}
		}
	});

	test("names the items on a page", () => {
		expect(rangeOf(481, 20, 25)).toEqual({ start: 481, end: 481 });
		expect(rangeOf(480, 20, 5)).toEqual({ start: 81, end: 100 });
		expect(rangeOf(0, 20, 0)).toEqual({ start: 0, end: 0 });
	});
});

describe("keys and positions", () => {
	test("moves along the orientation", () => {
		expect(triggerTarget("ArrowRight", 2, 5, "horizontal", false)).toBe(3);
		expect(triggerTarget("ArrowRight", 4, 5, "horizontal", false)).toBe(4);
		expect(triggerTarget("ArrowRight", 4, 5, "horizontal", true)).toBe(0);
		expect(triggerTarget("ArrowUp", 0, 5, "vertical", true)).toBe(4);
		expect(triggerTarget("ArrowDown", 0, 5, "horizontal", false)).toBeNull();
		expect(triggerTarget("End", 0, 5, "vertical", false)).toBe(4);
	});

	test("moves the playhead", () => {
		expect(playheadTarget("ArrowRight", 24, 24)).toBe(24);
		expect(playheadTarget("PageDown", 1, 1000)).toBe(101);
		expect(playheadTarget("PageUp", 3, 24)).toBe(1);
		expect(playheadTarget("End", 3, 24)).toBe(24);
		expect(playheadTarget("a", 3, 24)).toBeNull();
		expect(pageAt(0, 24)).toBe(1);
		expect(pageAt(2, 24)).toBe(24);
		expect(pageAt(0.5, 1001)).toBe(501);
	});

	test("fills the track", () => {
		expect(trackFill(1, 5, "playhead")).toEqual({ start: 0, size: 0, at: 0 });
		expect(trackFill(5, 5, "playhead")).toEqual({ start: 0, size: 100, at: 100 });
		expect(trackFill(1, 4, "progress").size).toBe(25);
		expect(trackFill(4, 4, "block")).toEqual({ start: 75, size: 25, at: 100 });
		expect(trackFill(1000, 1000, "block").start).toBe(97);
		expect(trackFill(0, 0, "block").size).toBe(0);
	});
});
