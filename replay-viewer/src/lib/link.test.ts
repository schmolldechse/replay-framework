import { expect, test } from "bun:test";
import { isReportId, isSessionId, keyOf } from "./link";

const KEY = "A".repeat(43);

test("a key is read only from a well-formed fragment", () => {
  expect(keyOf(`#k=${KEY}`)).toBe(KEY);
  expect(keyOf("")).toBeUndefined();
  expect(keyOf(`#k=${KEY}x`)).toBeUndefined();
  expect(keyOf(`#key=${KEY}`)).toBeUndefined();
  expect(keyOf("#k=short")).toBeUndefined();
});

test("ids have a fixed alphabet and length", () => {
  expect(isSessionId("A".repeat(22))).toBe(true);
  expect(isSessionId("A".repeat(21))).toBe(false);
  expect(isReportId("abcd")).toBe(true);
  expect(isReportId("../etc")).toBe(false);
  expect(isReportId("a/b/c/d")).toBe(false);
});
