import { type Value, write } from "./value.ts";

/** One line of a value written out in full, one entry to a line. */
export interface Line {
	/** How deep the line lies in the value. */
	depth: number;
	/** The name the line starts with, for an entry of a map. */
	key?: string;
	/** What follows the name: a value, an opening or closing bracket, with its comma. */
	text: string;
	kind: "open" | "close" | "scalar";
}

/** The lines of a value, as `write` with an indent would break them, but with the parts of a line kept apart. */
export function lines(value: Value, depth = 0, key?: string, comma = ""): Line[] {
	if (!Array.isArray(value) && !(value instanceof Map)) return [{ depth, key, text: write(value) + comma, kind: "scalar" }];
	const [open, close] = Array.isArray(value) ? ["[", "]"] : ["{", "}"];
	const entries: [string, Value][] = Array.isArray(value) ? value.map((entry, index) => [String(index), entry]) : [...value];
	if (entries.length === 0) return [{ depth, key, text: open + close + comma, kind: "scalar" }];
	return [
		{ depth, key, text: open, kind: "open" },
		...entries.flatMap(([name, entry], index) =>
			lines(entry, depth + 1, Array.isArray(value) ? undefined : name, index < entries.length - 1 ? "," : "")
		),
		{ depth, text: close + comma, kind: "close" }
	];
}
