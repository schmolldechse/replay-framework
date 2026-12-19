// The markers of a replay as the editor sees them: a list of objects, each with
// a time (`at`), a kind (`type`), an optional `style` and the fields of its kind.
import type { Row } from "./form.ts";
import { type Definitions, problems, type Problem, resolve, type Shape } from "./shape.ts";
import { Num, type Value } from "./value.ts";

/** The key the framework registers for the markers of a replay. */
export const MARKERS_KEY = "replay:markers";
/** The most markers a replay keeps; the server drops the rest. */
export const MAX_MARKERS = 1024;

/** One marker of the list, by its place in it. */
export interface Marker {
	index: number;
	/** In seconds; absent while the time is not one. */
	at: number | undefined;
	kind: string;
	style: string | undefined;
	/** The fields of its kind, in a line. */
	detail: string;
}

/** Whether a shape under a key is the list of markers, with a union of kinds as its items. */
export function isMarkerShape(key: string, shape: Shape, known: Definitions): boolean {
	if (key !== MARKERS_KEY || shape.kind !== "list") return false;
	const items = resolve(shape.items, known);
	return items.kind === "union" && items.discriminator === "type";
}

/** Whether a row is the list of markers. */
export const isMarkerList = (row: Row): boolean => isMarkerShape(row.key, row.shape, row.known);

/**
 * Whether a value is a list the marker editor can take: each marker an object
 * with a kind. What a kind says about its fields is only checked for the kinds
 * the shape knows; a marker of another kind is kept as it is.
 */
export const fitsMarkers = (value: Value): boolean =>
	Array.isArray(value) && value.every((item) => item instanceof Map && typeof item.get("type") === "string");

/** The problems of the markers of the kinds the shape knows. */
export function markerProblems(shape: Shape, value: Value, known: Definitions): Problem[] {
	if (shape.kind !== "list" || !Array.isArray(value)) return [];
	const items = resolve(shape.items, known);
	if (items.kind !== "union") return [];
	const names = items.variants.map((entry) => entry.name);
	return value.flatMap((item, index) =>
		item instanceof Map && names.includes(String(item.get("type"))) ? problems(items, item, known, [index]) : []
	);
}

/** The shape of one marker. */
export function itemShape(row: Row): Shape {
	if (row.shape.kind !== "list") throw new Error("not a list");
	return resolve(row.shape.items, row.known);
}

/** The kinds a marker can be added as. */
export function kinds(row: Row): string[] {
	const items = itemShape(row);
	return items.kind === "union" ? items.variants.map((variant) => variant.name) : [];
}

const DURATION = /^(-)?P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:[.,]\d+)?)S)?)?$/i;

/** The seconds of an ISO 8601 duration such as PT1M5.5S, or undefined. */
export function seconds(duration: string): number | undefined {
	const found = DURATION.exec(duration.trim());
	if (!found || !/\d/.test(duration)) return undefined;
	const [, sign, days, hours, minutes, secs] = found;
	const total =
		Number(days ?? 0) * 86400 + Number(hours ?? 0) * 3600 + Number(minutes ?? 0) * 60 + Number((secs ?? "0").replace(",", "."));
	return sign ? -total : total;
}

/** An ISO 8601 duration of seconds, in milliseconds. */
export function duration(total: number): string {
	const text = Math.max(0, total)
		.toFixed(3)
		.replace(/\.?0+$/, "");
	return `PT${text || "0"}S`;
}

/** 0:45.000, or 1:02:03.250 from an hour on. */
export function clock(total: number): string {
	const millis = Math.round(Math.max(0, total) * 1000);
	const whole = Math.floor(millis / 1000);
	const hours = Math.floor(whole / 3600);
	const minutes = Math.floor((whole % 3600) / 60);
	const rest = String(whole % 60).padStart(2, "0");
	const fraction = String(millis % 1000).padStart(3, "0");
	return hours > 0 ? `${hours}:${String(minutes).padStart(2, "0")}:${rest}.${fraction}` : `${minutes}:${rest}.${fraction}`;
}

/** The markers of a list, in the order they are stored in. */
export function markers(row: Row): Marker[] {
	if (!Array.isArray(row.value)) return [];
	return row.value.map((item, index) => {
		const entries = item instanceof Map ? item : new Map<string, Value>();
		const at = entries.get("at");
		const style = entries.get("style");
		return {
			index,
			at: typeof at === "string" ? seconds(at) : undefined,
			kind: String(entries.get("type") ?? ""),
			style: typeof style === "string" && style ? style : undefined,
			detail: detail(entries)
		};
	});
}

/** The first plain fields of a marker's kind, in a line. */
function detail(entries: Map<string, Value>): string {
	const told: string[] = [];
	for (const [name, value] of entries) {
		if (name === "at" || name === "type" || name === "style") continue;
		if (value instanceof Map || Array.isArray(value) || value === null) continue;
		told.push(`${name}: ${value instanceof Num ? value.text : String(value)}`);
		if (told.length === 3) break;
	}
	return told.join(", ");
}

const NAMED: Record<string, string> = {
	black: "#000000",
	dark_blue: "#0000aa",
	dark_green: "#00aa00",
	dark_aqua: "#00aaaa",
	dark_red: "#aa0000",
	dark_purple: "#aa00aa",
	gold: "#ffaa00",
	gray: "#aaaaaa",
	grey: "#aaaaaa",
	dark_gray: "#555555",
	dark_grey: "#555555",
	blue: "#5555ff",
	green: "#55ff55",
	aqua: "#55ffff",
	red: "#ff5555",
	light_purple: "#ff55ff",
	yellow: "#ffff55",
	white: "#ffffff"
};

/** What the plugin draws for a marker without a style. */
export const DEFAULT_COLOUR = "#f0efec";

const TAG = /<\s*(\/?)\s*([^<>]*?)\s*>/g;

/**
 * The colour the overlay draws a marker in: the first colour of its MiniMessage
 * style. Colours, `color:`, and the first colour of `gradient` and `transition`
 * are read; the rainbow and any other tag give the default, as the colour of a
 * rainbow is not known here.
 */
export function colour(style: string | undefined): string {
	if (!style) return DEFAULT_COLOUR;
	for (const [, closing, body] of style.matchAll(TAG)) {
		if (closing) continue;
		const parts = body!.split(":").map((part) => part.trim().toLowerCase());
		const [name, ...args] = parts;
		const direct = hex(name!) ?? NAMED[name!];
		if (direct) return direct;
		if (name === "color" || name === "colour" || name === "c") {
			const found = hex(args[0] ?? "") ?? NAMED[args[0] ?? ""];
			return found ?? DEFAULT_COLOUR;
		}
		if (name === "gradient" || name === "transition") {
			const first = args.find((argument) => hex(argument) ?? NAMED[argument]);
			return first ? (hex(first) ?? NAMED[first]!) : DEFAULT_COLOUR;
		}
	}
	return DEFAULT_COLOUR;
}

const hex = (text: string) => (/^#[\da-f]{6}$/.test(text) ? text : undefined);
