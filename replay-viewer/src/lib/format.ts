// Number formatting shared by every view. English, as the rest of the project.

const integer = new Intl.NumberFormat("en", { maximumFractionDigits: 0 });
const compactFormat = new Intl.NumberFormat("en", { notation: "compact", maximumFractionDigits: 1 });

export const count = (value: number) => integer.format(value);

export const compact = (value: number) => compactFormat.format(value);

const moment = new Intl.DateTimeFormat("en", { dateStyle: "medium", timeStyle: "short" });

/** A point in time in the browser's time zone; what cannot be read stays as it came. */
export function dateTime(timestamp: string): string {
	const time = new Date(timestamp);
	return Number.isNaN(time.getTime()) ? timestamp : moment.format(time);
}

const one = (value: number) => (value >= 100 ? value.toFixed(0) : value >= 10 ? value.toFixed(1) : value.toFixed(2));

export function bytes(value: number): string {
	const units = ["B", "KiB", "MiB", "GiB", "TiB"];
	let scaled = value;
	let unit = 0;
	while (Math.abs(scaled) >= 1024 && unit < units.length - 1) {
		scaled /= 1024;
		unit++;
	}
	return unit === 0 ? `${integer.format(scaled)} B` : `${one(scaled)} ${units[unit]}`;
}

/** A measured duration: 0.40 ms, 312 ms, 1.05 s, 3 min 26 s. */
export function duration(nanos: number): string {
	const ms = nanos / 1e6;
	if (ms < 1) return `${ms.toFixed(2)} ms`;
	if (ms < 1000) return `${one(ms)} ms`;
	const seconds = ms / 1000;
	if (seconds < 60) return `${one(seconds)} s`;
	const minutes = Math.floor(seconds / 60);
	if (minutes < 60) return `${minutes} min ${Math.floor(seconds % 60)} s`;
	return `${Math.floor(minutes / 60)} h ${minutes % 60} min`;
}

/** Like `duration`, for what can be far shorter than a millisecond: 800 ns, 95.2 µs. */
export function preciseDuration(nanos: number): string {
	if (nanos < 1e3) return `${integer.format(nanos)} ns`;
	if (nanos < 1e6) return `${one(nanos / 1e3)} µs`;
	return duration(nanos);
}

/** A position on the replay's timeline: 0:04, 3:26, 1:02:03. */
export function clock(nanos: number): string {
	const total = Math.max(0, Math.floor(nanos / 1e9));
	const hours = Math.floor(total / 3600);
	const minutes = Math.floor((total % 3600) / 60);
	const seconds = String(total % 60).padStart(2, "0");
	return hours > 0 ? `${hours}:${String(minutes).padStart(2, "0")}:${seconds}` : `${minutes}:${seconds}`;
}

export const percent = (part: number, whole: number) =>
	whole > 0 ? `${((100 * part) / whole).toFixed(part / whole < 0.1 ? 1 : 0)}%` : "–";

/** A part of a whole with one decimal, so that shares can be compared: 71.2%, 0.4%, <0.1%. */
export function share(part: number, whole: number): string {
	if (whole <= 0) return "–";
	const value = (100 * part) / whole;
	return value > 0 && value < 0.1 ? "<0.1%" : `${value.toFixed(1)}%`;
}

/** The last part of a namespaced identifier: minecraft:level_chunk_with_light -> level_chunk_with_light. */
export const shortName = (name: string) => name.slice(name.lastIndexOf(":") + 1) || name;
