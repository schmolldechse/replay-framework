import { expect, test } from "bun:test";
import { withItem } from "./helpers.ts";

test("adds a checked item once, at the end", () => {
	expect(withItem(["a"], "b", true)).toEqual(["a", "b"]);
	expect(withItem(["a", "b"], "a", true)).toEqual(["a", "b"]);
});

test("removes an unchecked item and leaves the others", () => {
	expect(withItem(["a", "b"], "a", false)).toEqual(["b"]);
	expect(withItem(["a"], "c", false)).toEqual(["a"]);
});
