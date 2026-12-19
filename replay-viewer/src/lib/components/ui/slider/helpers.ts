/** More ticks than this are not drawn: they would be a solid bar. */
const MOST_TICKS = 500;
/** Steps a page key moves. */
const PAGE = 10;

export interface Scale {
	min: number;
	max: number;
	step: number | number[];
}

const clamp = (value: number, low: number, high: number) => Math.min(Math.max(value, low), high);

/** The decimals of a step, so that sums of it have no rounding tail. */
function decimals(value: number): number {
	const [coefficient = "", exponent = "0"] = value.toString().split("e");
	return Math.max(0, (coefficient.split(".")[1]?.length ?? 0) - Number(exponent));
}

const stops = ({ min, max, step }: Scale & { step: number[] }) =>
	[...new Set(step)].filter((stop) => stop >= min && stop <= max).sort((a, b) => a - b);

/** The nearest value a thumb can take. The ends are always among them. */
export function snap(value: number, scale: Scale): number {
	const { min, max, step } = scale;
	const bounded = clamp(value, min, max);
	if (Array.isArray(step)) {
		const [first = min, ...rest] = stops({ min, max, step });
		return rest.reduce((best, stop) => (Math.abs(stop - bounded) < Math.abs(best - bounded) ? stop : best), first);
	}
	if (!(step > 0)) return bounded;
	if (bounded === max) return max;
	const stepped = min + Math.round((bounded - min) / step) * step;
	return clamp(Number(stepped.toFixed(Math.max(decimals(step), decimals(min)))), min, max);
}

/** The values that get a tick: every step, or the listed ones. */
export function ticks(scale: Scale): number[] {
	const { min, max, step } = scale;
	if (Array.isArray(step)) return stops({ min, max, step });
	if (!(step > 0) || (max - min) / step > MOST_TICKS) return [];
	const count = Math.floor((max - min) / step + 1e-9);
	return Array.from({ length: count + 1 }, (_, index) => Number((min + index * step).toFixed(decimals(step))));
}

/** Where a key takes a value; `undefined` for any other key. */
export function keyValue(key: string, value: number, scale: Scale, rtl: boolean): number | undefined {
	if (key === "Home") return snap(scale.min, scale);
	if (key === "End") return snap(scale.max, scale);
	const forward = key === "ArrowUp" || key === "PageUp" || key === (rtl ? "ArrowLeft" : "ArrowRight");
	const backward = key === "ArrowDown" || key === "PageDown" || key === (rtl ? "ArrowRight" : "ArrowLeft");
	if (!forward && !backward) return undefined;
	const count = key.startsWith("Page") ? PAGE : 1;
	const direction = forward ? 1 : -1;
	const { step } = scale;
	if (Array.isArray(step)) {
		const list = stops({ ...scale, step });
		const current = list.indexOf(snap(value, scale));
		return list[clamp(current + direction * count, 0, list.length - 1)] ?? value;
	}
	return snap(value + direction * count * (step > 0 ? step : 1), scale);
}

/**
 * The values after thumb `index` moved to `next`. With `sort` they stay in
 * order, and the returned index is where the moved thumb now is.
 */
export function moved(values: number[], index: number, next: number, sort: boolean): { values: number[]; index: number } {
	const result = values.with(index, next);
	if (!sort) return { values: result, index };
	const order = result.map((value, at) => ({ value, at })).sort((a, b) => a.value - b.value || a.at - b.at);
	return { values: order.map((entry) => entry.value), index: order.findIndex((entry) => entry.at === index) };
}

/** The thumb a press next to the track picks up. */
export function nearest(values: number[], target: number): number {
	let best = 0;
	for (let index = 1; index < values.length; index++) {
		const distance = Math.abs(values[index]! - target);
		const known = Math.abs(values[best]! - target);
		// Where two lie on each other, the one that can move that way.
		if (distance < known || (distance === known && target > values[index]!)) best = index;
	}
	return best;
}

export function percent(value: number, { min, max }: Scale): number {
	return max > min ? ((clamp(value, min, max) - min) / (max - min)) * 100 : 0;
}

/**
 * Where `at` percent lie along the track, as a CSS length. `contain` shifts by
 * up to half a thumb, so that the thumb never leaves the track.
 */
export function offset(at: number, contain: boolean, padding: number | undefined): string {
	if (padding !== undefined) return `${padding + (at * (100 - 2 * padding)) / 100}%`;
	if (!contain) return `${at}%`;
	return `calc(${at}% + ${Number((0.5 - at / 100).toFixed(4))} * var(--slider-thumb-size))`;
}

/** The value under a pointer `along` a track of `length`, both in pixels. */
export function valueAt(along: number, length: number, inset: number, scale: Scale): number {
	const usable = length - 2 * inset;
	const ratio = usable > 0 ? clamp((along - inset) / usable, 0, 1) : 0;
	return snap(scale.min + ratio * (scale.max - scale.min), scale);
}
