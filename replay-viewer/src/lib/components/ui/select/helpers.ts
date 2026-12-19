import type {
	SelectAlign,
	SelectCollisionPadding,
	SelectDismissBehavior,
	SelectSide,
	SelectSticky,
	SelectType
} from "./types.ts";

export type SelectValueData = string | string[] | undefined;

export function selectedValues(value: SelectValueData): string[] {
	if (value === undefined || value === "") return [];
	return Array.isArray(value) ? value : [value];
}

/**
 * The value after the user picked `item`; `undefined` as a result means that
 * nothing changes. `order` keeps a multiple value in the order of the options.
 */
export function picked(
	type: SelectType,
	value: SelectValueData,
	item: string,
	allowDeselect: boolean,
	order: string[]
): { value: SelectValueData } | undefined {
	const current = selectedValues(value);
	if (type === "single") {
		if (current[0] !== item) return { value: item };
		return allowDeselect ? { value: undefined } : undefined;
	}
	const next = current.includes(item) ? current.filter((entry) => entry !== item) : [...current, item];
	const position = (entry: string) => (order.indexOf(entry) + 1 || order.length + 1) - 1;
	return { value: next.sort((a, b) => position(a) - position(b)) };
}

/** The index an arrow, Home or End moves to; `-1` is nothing highlighted. */
export function targetIndex(key: string, current: number, count: number, loop: boolean): number | undefined {
	if (count === 0) return undefined;
	if (key === "Home") return 0;
	if (key === "End") return count - 1;
	if (key !== "ArrowDown" && key !== "ArrowUp") return undefined;
	if (current < 0) return key === "ArrowDown" ? 0 : count - 1;
	const next = current + (key === "ArrowDown" ? 1 : -1);
	if (loop) return (next + count) % count;
	return Math.min(Math.max(next, 0), count - 1);
}

const normalized = (text: string) => text.trim().replace(/\s+/g, " ").toLocaleLowerCase();

/**
 * The option that `typed` jumps to. The same letter again goes to the next
 * option that starts with it; a longer text stays while it still matches.
 */
export function typeaheadIndex(texts: string[], typed: string, current: number): number | undefined {
	const letters = [...typed.toLocaleLowerCase()];
	const repeated = letters.every((letter) => letter === letters[0]);
	const search = repeated ? (letters[0] ?? "") : letters.join("");
	if (!search) return undefined;
	const start = repeated ? current + 1 : Math.max(current, 0);
	for (let step = 0; step < texts.length; step++) {
		const index = (start + step) % texts.length;
		if (normalized(texts[index]!).startsWith(search)) return index;
	}
	return undefined;
}

export interface Rect {
	x: number;
	y: number;
	width: number;
	height: number;
}

export interface PlacementOptions {
	side: SelectSide;
	sideOffset: number;
	align: SelectAlign;
	alignOffset: number;
	avoidCollisions: boolean;
	collisionPadding: SelectCollisionPadding;
	arrowPadding: number;
	sticky: SelectSticky;
	arrow: { width: number; height: number };
}

export interface Placement {
	x: number;
	y: number;
	side: SelectSide;
	align: SelectAlign;
	/** Where the arrow starts along the edge that faces the anchor. */
	arrowOffset: number;
	availableWidth: number;
	availableHeight: number;
	transformOrigin: string;
	/** The anchor is entirely outside the boundary. */
	detached: boolean;
}

const OPPOSITE = { top: "bottom", bottom: "top", left: "right", right: "left" } as const;

const clamp = (value: number, low: number, high: number) => Math.min(Math.max(value, low), Math.max(low, high));

/** Where a list of `size` goes next to `anchor`, both in the coordinates of `boundary`. */
export function computePlacement(
	anchor: Rect,
	size: Omit<Rect, "x" | "y">,
	boundary: Rect,
	options: PlacementOptions
): Placement {
	const { sideOffset, align, alignOffset, avoidCollisions, collisionPadding, arrowPadding, sticky, arrow } = options;
	const pad = (side: SelectSide) => (typeof collisionPadding === "number" ? collisionPadding : (collisionPadding[side] ?? 0));
	const edge = {
		left: boundary.x + pad("left"),
		top: boundary.y + pad("top"),
		right: boundary.x + boundary.width - pad("right"),
		bottom: boundary.y + boundary.height - pad("bottom")
	};

	const distance = sideOffset + arrow.height;
	const space = {
		top: anchor.y - edge.top - distance,
		bottom: edge.bottom - anchor.y - anchor.height - distance,
		left: anchor.x - edge.left - distance,
		right: edge.right - anchor.x - anchor.width - distance
	};

	let side = options.side;
	const vertical = side === "top" || side === "bottom";
	const needed = vertical ? size.height : size.width;
	if (avoidCollisions && space[side] < needed && space[OPPOSITE[side]] > space[side]) side = OPPOSITE[side];

	// A list higher than the room on its side is cut down to it and scrolls.
	const width = size.width;
	const height = vertical && avoidCollisions ? Math.min(size.height, Math.max(0, space[side])) : size.height;

	const [start, length, own, low, high] = vertical
		? [anchor.x, anchor.width, width, edge.left, edge.right]
		: [anchor.y, anchor.height, height, edge.top, edge.bottom];
	let cross = {
		start: start + alignOffset,
		center: start + (length - own) / 2 + alignOffset,
		end: start + length - own - alignOffset
	}[align];
	if (avoidCollisions) {
		cross = clamp(cross, low, high - own);
		// `partial` lets the list leave together with its anchor.
		if (sticky === "partial") cross = clamp(cross, start - own, start + length);
	}

	const main = {
		top: anchor.y - distance - height,
		bottom: anchor.y + anchor.height + distance,
		left: anchor.x - distance - width,
		right: anchor.x + anchor.width + distance
	}[side];

	const arrowOffset = clamp(start + length / 2 - cross - arrow.width / 2, arrowPadding, own - arrow.width - arrowPadding);
	const tip = arrowOffset + arrow.width / 2;
	const origin = {
		top: [tip, height + arrow.height],
		bottom: [tip, -arrow.height],
		left: [width + arrow.height, tip],
		right: [-arrow.height, tip]
	}[side];

	return {
		x: vertical ? cross : main,
		y: vertical ? main : cross,
		side,
		align,
		arrowOffset,
		availableWidth: Math.max(0, vertical ? edge.right - edge.left : space[side]),
		availableHeight: Math.max(0, vertical ? space[side] : edge.bottom - edge.top),
		transformOrigin: `${origin[0]}px ${origin[1]}px`,
		detached:
			anchor.x + anchor.width < boundary.x ||
			anchor.x > boundary.x + boundary.width ||
			anchor.y + anchor.height < boundary.y ||
			anchor.y > boundary.y + boundary.height
	};
}

/** `nested`: there is a layer around the list that a `defer` value leaves the event to. */
export function shouldDismiss(behavior: SelectDismissBehavior, nested: boolean): boolean {
	return behavior === "close" || (behavior === "defer-otherwise-close" && !nested);
}
