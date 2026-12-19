// What the server says a value looks like, and what follows from it: the
// inputs, a first value and what is wrong with one. The server's codec stays
// the judge; what is checked here only spares a round trip.
import type { ObjectShape, UnionShape, ValueShape } from "../generated/editor";
import { Num, NUMBER, type Path, same, type Value } from "./value";

/** A shape with its references resolved. */
export type Shape = Exclude<ValueShape, { kind: "ref" }>;

/** The objects and unions of a field's shape by their id. */
export type Definitions = ReadonlyMap<number, ObjectShape | UnionShape>;

export function definitions(shape: ValueShape, into = new Map<number, ObjectShape | UnionShape>()): Definitions {
	switch (shape.kind) {
		case "list":
			definitions(shape.items, into);
			break;
		case "map":
			definitions(shape.keys, into);
			definitions(shape.values, into);
			break;
		case "object":
			into.set(shape.id, shape);
			shape.properties.forEach((property) => definitions(property.type, into));
			break;
		case "union":
			into.set(shape.id, shape);
			shape.variants.forEach((variant) => definitions(variant.type, into));
			break;
	}
	return into;
}

export const resolve = (shape: ValueShape, known: Definitions): Shape =>
	shape.kind === "ref" ? (known.get(shape.id) ?? { kind: "any" }) : shape;

/** Whether a value of this shape has parts of its own. */
export const branches = (shape: Shape) => ["list", "map", "object", "union"].includes(shape.kind);

export function typeName(shape: Shape): string {
	switch (shape.kind) {
		case "text":
			return shape.format === "plain" ? "text" : shape.format === "uuid" ? "UUID" : shape.format;
		case "choice":
			return "enum";
		case "list":
			return shape.unique ? "set" : "list";
		case "object":
		case "union":
			return shape.name;
		case "any":
			return "JSON";
		default:
			return shape.kind;
	}
}

/** The properties of a union's variant; none when the variant is not known. */
function variantOf(shape: UnionShape, value: Value, known: Definitions) {
	const name = value instanceof Map ? value.get(shape.discriminator) : undefined;
	const found = shape.variants.find((variant) => variant.name === name);
	const type = found && resolve(found.type, known);
	return type?.kind === "object" ? type.properties : undefined;
}

/** Whether the inputs of a shape can hold a value. What does not fit is edited as JSON. */
export function fits(shape: Shape, value: Value, known: Definitions): boolean {
	const all = (items: Iterable<Value>, type: ValueShape) => [...items].every((item) => fits(resolve(type, known), item, known));
	const properties = (entries: Map<string, Value>, list: ObjectShape["properties"], besides?: string) =>
		[...entries].every(([key, item]) => {
			if (key === besides) return true;
			const property = list.find((entry) => entry.name === key);
			return property !== undefined && fits(resolve(property.type, known), item, known);
		});
	switch (shape.kind) {
		case "any":
			return true;
		case "text":
		case "choice":
			return typeof value === "string";
		case "integer":
		case "number":
			return value instanceof Num;
		case "boolean":
			return typeof value === "boolean";
		case "list":
			return Array.isArray(value) && all(value, shape.items);
		case "map":
			return value instanceof Map && all(value.values(), shape.values);
		case "object":
			return value instanceof Map && properties(value, shape.properties);
		case "union": {
			const list = variantOf(shape, value, known);
			return list !== undefined && properties(value as Map<string, Value>, list, shape.discriminator);
		}
	}
}

/** The value a new input starts with. */
export function initial(shape: Shape, known: Definitions, depth = 0): Value {
	const filled = (list: ObjectShape["properties"], entries = new Map<string, Value>()) => {
		for (const property of list) {
			const type = resolve(property.type, known);
			// A container may be left out, but an empty one is easier to fill.
			if ((property.required || type.kind === "list" || type.kind === "map") && depth < 8)
				entries.set(property.name, initial(type, known, depth + 1));
		}
		return entries;
	};
	switch (shape.kind) {
		case "text":
			return shape.format === "duration" ? "PT0S" : "";
		case "integer":
		case "number":
			return new Num("0");
		case "boolean":
			return false;
		case "choice":
			return shape.values[0] ?? "";
		case "list":
			return [];
		case "object":
			return filled(shape.properties);
		case "union": {
			const first = shape.variants[0]!;
			return variant(shape, first.name, known, depth);
		}
		default:
			return new Map();
	}
}

/** A first value of one variant of a union. */
export function variant(shape: UnionShape, name: string, known: Definitions, depth = 0): Value {
	const found = shape.variants.find((entry) => entry.name === name);
	const type = found ? resolve(found.type, known) : undefined;
	const entries = new Map<string, Value>([[shape.discriminator, name]]);
	if (type?.kind === "object")
		for (const [key, value] of initial(type, known, depth + 1) as Map<string, Value>) entries.set(key, value);
	return entries;
}

/** One part of a value that has parts. */
export interface Part {
	name: string;
	segment: string | number;
	shape: Shape;
	/** Absent for a property without a value. */
	value?: Value;
	/** It can be taken out: an element, an entry or an optional property. */
	removable: boolean;
	/** The property of a union that names its variant. */
	selects?: UnionShape;
}

export function parts(shape: Shape, value: Value, known: Definitions): Part[] {
	const properties = (list: ObjectShape["properties"], entries: Map<string, Value>): Part[] =>
		list.map((property) => ({
			name: property.name,
			segment: property.name,
			shape: resolve(property.type, known),
			value: entries.get(property.name),
			removable: !property.required
		}));
	if (shape.kind === "list" && Array.isArray(value)) {
		const items = resolve(shape.items, known);
		return value.map((item, index) => ({
			name: `[${index}]`,
			segment: index,
			shape: items,
			value: item,
			removable: true
		}));
	}
	if (!(value instanceof Map)) return [];
	if (shape.kind === "map") {
		const values = resolve(shape.values, known);
		return [...value].map(([key, item]) => ({ name: key, segment: key, shape: values, value: item, removable: true }));
	}
	if (shape.kind === "object") return properties(shape.properties, value);
	if (shape.kind !== "union") return [];
	const named = value.get(shape.discriminator);
	return [
		{
			name: shape.discriminator,
			segment: shape.discriminator,
			shape: { kind: "choice", values: shape.variants.map((entry) => entry.name) },
			value: named,
			removable: false,
			selects: shape
		},
		...properties(variantOf(shape, value, known) ?? [], value)
	];
}

/** A line that tells values apart without opening them. */
export function summary(shape: Shape, value: Value, known: Definitions): string {
	if (shape.kind === "list" && Array.isArray(value)) return `${value.length} ${value.length === 1 ? "item" : "items"}`;
	if (shape.kind === "map" && value instanceof Map) return [...value.keys()].join(", ") || "empty";
	if (shape.kind === "union" && value instanceof Map) return String(value.get(shape.discriminator) ?? "");
	const told = parts(shape, value, known)
		.filter((part) => !branches(part.shape) && part.value !== undefined)
		.slice(0, 2)
		.map((part) => `${part.name}: ${part.value instanceof Num ? part.value.text : String(part.value)}`);
	return told.join(", ");
}

const FORMATS: Partial<Record<string, [RegExp, string]>> = {
	uuid: [/^[\da-f]{8}(-[\da-f]{4}){3}-[\da-f]{12}$/i, "Enter a UUID."],
	instant: [/^\d{4}-\d\d-\d\dT\d\d:\d\d(:\d\d(\.\d+)?)?(Z|[+-]\d\d:\d\d)$/i, "Enter an instant, such as 2026-12-07T10:15:30Z."],
	duration: [
		/^[+-]?P(?=.*\d)([+-]?\d+D)?(T(?=.*\d)([+-]?\d+H)?([+-]?\d+M)?([+-]?\d+([.,]\d+)?S)?)?$/i,
		"Enter a duration, such as PT30S or PT2M."
	],
	key: [/^([a-z\d_.-]+:)?[a-z\d_./-]+$/, "Enter a key, such as minecraft:overworld."]
};

/** What is wrong with a value that has no parts. */
export function problem(shape: Shape, value: Value): string | undefined {
	if (value === null) return "A value cannot be null; remove it instead.";
	if (shape.kind === "text" && typeof value === "string") {
		const format = FORMATS[shape.format];
		return format && !format[0].test(value) ? format[1] : undefined;
	}
	if (shape.kind === "integer" && value instanceof Num)
		return /^-?(0|[1-9]\d*)$/.test(value.text.trim()) ? undefined : "Enter a whole number.";
	if (shape.kind === "number" && value instanceof Num)
		return NUMBER.test(value.text.trim()) ? undefined : "Enter a number, such as 42 or -1.5.";
	if (shape.kind === "choice" && typeof value === "string")
		return shape.values.includes(value) ? undefined : "Choose one of the values.";
	return undefined;
}

export interface Problem {
	path: Path;
	message: string;
}

/** Everything that is wrong with a value that fits its shape. */
export function problems(shape: Shape, value: Value, known: Definitions, path: Path = []): Problem[] {
	if (!branches(shape)) {
		const message = problem(shape, value);
		return message ? [{ path, message }] : [];
	}
	const found = parts(shape, value, known).flatMap((part) =>
		part.value === undefined ? [] : problems(part.shape, part.value, known, [...path, part.segment])
	);
	if (shape.kind === "list" && shape.unique && Array.isArray(value)) {
		value.forEach((item, index) => {
			if (value.findIndex((other) => same(other, item)) < index)
				found.push({ path: [...path, index], message: "Each value only once." });
		});
	}
	return found;
}
