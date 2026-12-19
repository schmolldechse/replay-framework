import { expect, test } from "bun:test";
import { compositionProblems, idSegment, selectedTab, targetIndex } from "./helpers.ts";

const tabs = [
	{ value: "a", disabled: true },
	{ value: "b", disabled: false },
	{ value: "c", disabled: false }
];

test("shows the wanted tab or else the first enabled one", () => {
	expect(selectedTab(tabs, "c")).toBe("c");
	expect(selectedTab(tabs, undefined)).toBe("b");
	expect(selectedTab(tabs, "a")).toBe("b");
	expect(selectedTab(tabs, "gone")).toBe("b");
	expect(selectedTab([], "c")).toBeUndefined();
});

test("keeps the value while every tab is disabled", () => {
	const off = tabs.map((tab) => ({ ...tab, disabled: true }));
	expect(selectedTab(off, "c")).toBe("c");
	expect(selectedTab(off, undefined)).toBe("a");
});

test("moves along the orientation only", () => {
	expect(targetIndex("ArrowRight", "horizontal", false, 0, 3, true)).toBe(1);
	expect(targetIndex("ArrowDown", "horizontal", false, 0, 3, true)).toBeNull();
	expect(targetIndex("ArrowDown", "vertical", false, 2, 3, true)).toBe(0);
	expect(targetIndex("ArrowDown", "vertical", false, 2, 3, false)).toBe(2);
	expect(targetIndex("ArrowLeft", "horizontal", true, 0, 3, true)).toBe(1);
	expect(targetIndex("End", "horizontal", false, 0, 3, true)).toBe(2);
});

test("makes different ids from different values", () => {
	expect(idSegment("a b")).not.toContain(" ");
	expect(idSegment("a b")).not.toBe(idSegment("ab"));
});

test("names what does not fit together", () => {
	const two = [tabs[1]!, tabs[2]!];
	expect(compositionProblems(two, ["b", "c"], "c")).toEqual([]);
	expect(compositionProblems(two, ["b", "d"], undefined)).toEqual([
		'TabsTrigger "c" has no TabsPanel.',
		'TabsPanel "d" has no TabsTrigger.'
	]);
	expect(compositionProblems(two, ["b", "c"], "x")).toHaveLength(1);
	expect(compositionProblems([...two, tabs[1]!], ["b", "c", "c"], undefined)).toHaveLength(2);
});
