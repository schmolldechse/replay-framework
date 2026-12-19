// A JSON value as the editor holds it. Numbers keep their text, so a large one
// is not rounded and one half typed is not lost; objects are maps, so their
// keys keep their order and none of them is special.

export class Num {
	constructor(readonly text: string) {}
}

export type Value = string | boolean | null | Num | Value[] | Map<string, Value>;

/** The way to a part of a value: keys of objects and indices of arrays. */
export type Path = (string | number)[];

export const NUMBER = /^-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?$/;

const MAX_DEPTH = 200;
const TOKEN = /\s*([[\]{},:]|true|false|null|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?|"(?:[^"\\\u0000-\u001f]|\\.)*")\s*/y;

/** The value of one JSON text, or undefined when it is not one. No key may occur twice. */
export function parse(json: string): Value | undefined {
	TOKEN.lastIndex = 0;
	let position = 0;
	const next = (): string => {
		TOKEN.lastIndex = position;
		const found = TOKEN.exec(json);
		if (!found) throw new SyntaxError();
		position = TOKEN.lastIndex;
		return found[1]!;
	};
	const text = (token: string): string => {
		if (!token.startsWith('"')) throw new SyntaxError();
		return JSON.parse(token) as string;
	};
	const value = (token: string, depth: number): Value => {
		if (depth > MAX_DEPTH) throw new SyntaxError();
		if (token === "true") return true;
		if (token === "false") return false;
		if (token === "null") return null;
		if (token.startsWith('"')) return text(token);
		if (token === "[") {
			const items: Value[] = [];
			for (let item = next(); item !== "]";) {
				items.push(value(item, depth + 1));
				const then = next();
				if (then === "]") break;
				if (then !== ",") throw new SyntaxError();
				item = next();
				if (item === "]") throw new SyntaxError();
			}
			return items;
		}
		if (token === "{") {
			const entries = new Map<string, Value>();
			for (let name = next(); name !== "}";) {
				const key = text(name);
				if (entries.has(key) || next() !== ":") throw new SyntaxError();
				entries.set(key, value(next(), depth + 1));
				const then = next();
				if (then === "}") break;
				if (then !== ",") throw new SyntaxError();
				name = next();
				if (name === "}") throw new SyntaxError();
			}
			return entries;
		}
		if (NUMBER.test(token)) return new Num(token);
		throw new SyntaxError();
	};
	try {
		const parsed = value(next(), 0);
		return position === json.length ? parsed : undefined;
	} catch {
		return undefined;
	}
}

/** Compact JSON text, or indented by `indent`. A number is written as its text stands. */
export function write(value: Value, indent = "", margin = ""): string {
	if (value instanceof Num) return value.text.trim();
	if (!Array.isArray(value) && !(value instanceof Map)) return JSON.stringify(value);
	const inner = margin + indent;
	const parts = Array.isArray(value)
		? value.map((item) => write(item, indent, inner))
		: [...value].map(([key, item]) => `${JSON.stringify(key)}:${indent ? " " : ""}${write(item, indent, inner)}`);
	const [open, close] = Array.isArray(value) ? ["[", "]"] : ["{", "}"];
	if (!indent || !parts.length) return open + parts.join(",") + close;
	return `${open}\n${inner}${parts.join(`,\n${inner}`)}\n${margin}${close}`;
}

export const same = (a: Value | undefined, b: Value | undefined): boolean =>
	a === undefined || b === undefined ? a === b : write(a) === write(b);

export function valueAt(value: Value | undefined, path: Path): Value | undefined {
	for (const part of path) {
		if (Array.isArray(value)) value = value[Number(part)];
		else if (value instanceof Map) value = value.get(String(part));
		else return undefined;
	}
	return value;
}

/** A copy with the part at `path` replaced, or taken out when `next` is undefined. */
export function withValue(value: Value, path: Path, next: Value | undefined): Value {
	const [part, ...rest] = path;
	if (part === undefined) return next ?? value;
	if (Array.isArray(value)) {
		const items = [...value];
		const index = Number(part);
		if (rest.length) items[index] = withValue(items[index]!, rest, next);
		else if (next === undefined) items.splice(index, 1);
		else items[index] = next;
		return items;
	}
	if (value instanceof Map) {
		const entries = new Map(value);
		const key = String(part);
		if (rest.length) entries.set(key, withValue(entries.get(key)!, rest, next));
		else if (next === undefined) entries.delete(key);
		else entries.set(key, next);
		return entries;
	}
	return value;
}

/** One part of a value that differs, such as `rounds[1].winner`. */
export interface Change {
	path: string;
	/** Absent where there was no value. */
	before?: string;
	/** Absent where the value is taken out. */
	after?: string;
}

function leaves(value: Value | undefined, path: string, into: Map<string, string>): Map<string, string> {
	if (value === undefined) return into;
	if (Array.isArray(value) && value.length) {
		value.forEach((item, index) => leaves(item, `${path}[${index}]`, into));
	} else if (value instanceof Map && value.size) {
		value.forEach((item, key) => leaves(item, `${path}.${key}`, into));
	} else {
		into.set(path, typeof value === "string" ? value : write(value));
	}
	return into;
}

/** The leaves that differ between two values, in the order of the older one and then of the newer. */
export function changes(before: Value | undefined, after: Value | undefined, name: string): Change[] {
	const old = leaves(before, name, new Map());
	const now = leaves(after, name, new Map());
	return [...new Set([...old.keys(), ...now.keys()])]
		.filter((path) => old.get(path) !== now.get(path))
		.map((path) => ({ path, before: old.get(path), after: now.get(path) }));
}
