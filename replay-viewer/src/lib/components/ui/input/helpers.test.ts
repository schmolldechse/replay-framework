import { expect, test } from "bun:test";
import { describedBy } from "./helpers.ts";

test("joins ids and id lists without repeats", () => {
	expect(describedBy("a-description", "a-error", "own  a-error")).toBe("a-description a-error own");
});

test("is absent when nothing describes the control", () => {
	expect(describedBy(undefined, false, null, "")).toBeUndefined();
});
