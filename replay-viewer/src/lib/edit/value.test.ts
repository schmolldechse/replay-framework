import { describe, expect, test } from "bun:test";
import { changes, Num, parse, withValue, write } from "./value";

describe("editor values", () => {
	test("reads and writes JSON without rounding or reordering", () => {
		const json = '{"b":9007199254740993,"a":[true,null,"x\\n"],"__proto__":1.50}';
		expect(write(parse(json)!)).toBe(json);
		expect(parse("7")).toEqual(new Num("7"));
	});

	test("refuses what is not one value", () => {
		for (const json of ["", "{", "[1,]", '{"a":1,}', '{"a":1,"a":2}', "1 2", "01", "{a:1}"])
			expect(parse(json)).toBeUndefined();
	});

	test("copies on change", () => {
		const value = parse('{"list":[1,2]}')!;
		expect(write(withValue(value, ["list", 0], undefined))).toBe('{"list":[2]}');
		expect(write(value)).toBe('{"list":[1,2]}');
	});

	test("names the leaves that differ", () => {
		expect(
			changes(parse('{"rounds":[{"winner":"RED"}],"overtime":"PT1S"}'), parse('{"rounds":[{"winner":"BLUE"}]}'), "match")
		).toEqual([
			{ path: "match.rounds[0].winner", before: "RED", after: "BLUE" },
			{ path: "match.overtime", before: "PT1S", after: undefined }
		]);
	});
});
