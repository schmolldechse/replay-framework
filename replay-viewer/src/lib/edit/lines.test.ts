import { expect, test } from "bun:test";
import { lines } from "./lines.ts";
import { parse, write } from "./value.ts";

const of = (json: string) => lines(parse(json)!);
/** The lines put back together as `write` with an indent writes them. */
const joined = (json: string) =>
	of(json)
		.map((line) => `${"  ".repeat(line.depth)}${line.key === undefined ? "" : `${JSON.stringify(line.key)}: `}${line.text}`)
		.join("\n");

test("a plain value is one line", () => {
	expect(of('"x"')).toEqual([{ depth: 0, key: undefined, text: '"x"', kind: "scalar" }]);
	expect(of("12.50")[0]!.text).toBe("12.50");
	expect(of("null")[0]!.text).toBe("null");
});

test("breaks a map and a list one entry to a line, with commas between", () => {
	expect(of('{"a":1,"b":[true,"c"]}').map((line) => [line.depth, line.key, line.text])).toEqual([
		[0, undefined, "{"],
		[1, "a", "1,"],
		[1, "b", "["],
		[2, undefined, "true,"],
		[2, undefined, '"c"'],
		[1, undefined, "]"],
		[0, undefined, "}"]
	]);
});

test("an empty map or list stays on its line", () => {
	expect(of('{"a":{},"b":[]}').map((line) => [line.key, line.text])).toEqual([
		[undefined, "{"],
		["a", "{},"],
		["b", "[]"],
		[undefined, "}"]
	]);
});

test("reads like the indented JSON of write", () => {
	for (const json of [
		'{"teams":{"RED":{"name":"Red","members":["a","b"]}},"rounds":[{"n":1}],"x":[],"y":{}}',
		"[1,[2,[3]]]",
		'"text"'
	]) {
		expect(joined(json)).toBe(write(parse(json)!, "  "));
	}
});
