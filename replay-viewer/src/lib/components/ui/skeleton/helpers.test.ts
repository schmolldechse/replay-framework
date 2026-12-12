import { expect, test } from "bun:test";
import { dimension, sizeStyle } from "./helpers.ts";

test("reads numbers as pixels and keeps CSS lengths", () => {
	expect(dimension(24)).toBe("24px");
	expect(dimension(" 45% ")).toBe("45%");
	expect(dimension(".5rem")).toBe(".5rem");
	expect(dimension("calc(100% - 2rem)")).toBe("calc(100% - 2rem)");
	expect(dimension("clamp(4rem, 50%, 20rem)")).toBe("clamp(4rem, 50%, 20rem)");
});

test("drops what is not a length", () => {
	for (const value of [undefined, "", -1, Number.NaN, "12", "red", "10px; color: red", "calc(1px); top: 0"]) {
		expect(dimension(value)).toBeUndefined();
	}
});

test("gives a circle one size for both sides", () => {
	expect(sizeStyle("circle", 28, undefined)).toBe("width: 28px; height: 28px");
	expect(sizeStyle("circle", undefined, "3rem")).toBe("width: 3rem; height: 3rem");
});

test("sets only the sides that were given", () => {
	expect(sizeStyle("block", "50%", undefined)).toBe("width: 50%");
	expect(sizeStyle("text", undefined, undefined)).toBeUndefined();
});
