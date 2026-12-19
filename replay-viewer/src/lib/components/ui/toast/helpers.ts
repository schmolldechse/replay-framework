import type {
	ToastAlign,
	ToastMessage,
	ToastOptions,
	ToastRecord,
	ToastSide,
	ToastSwipeDirection,
	ToastUpdate
} from "./types.ts";

const MINIMUM_DURATION = 5000;

export function checkDuration(duration: number | null | undefined): void {
	if (duration == null) return;
	if (!Number.isFinite(duration) || duration < MINIMUM_DURATION) {
		throw new Error(`A toast duration is null or at least ${MINIMUM_DURATION} milliseconds.`);
	}
}

function checked(record: ToastRecord): ToastRecord {
	if (!record.title.trim()) throw new Error("A toast needs a title.");
	if (record.action && !record.action.label.trim()) throw new Error("A toast action needs a label.");
	checkDuration(record.duration);
	return record;
}

/** Adds a toast, or updates the one that already has its id. */
export function addToast(list: ToastRecord[], options: ToastOptions, id: string): ToastRecord[] {
	if (list.some((record) => record.id === id)) return updateToast(list, id, options)!;
	const record = checked({
		...options,
		id,
		variant: options.variant ?? "neutral",
		priority: options.priority ?? "normal",
		dismissible: options.dismissible ?? true,
		revision: 0,
		ending: false
	});
	return [...list, record];
}

/** `undefined` when there is no such toast. A toast on its way out comes back. */
export function updateToast(list: ToastRecord[], id: string, update: ToastUpdate): ToastRecord[] | undefined {
	const index = list.findIndex((record) => record.id === id);
	if (index < 0) return undefined;
	const before = list[index]!;
	return list.with(
		index,
		checked({
			...before,
			...update,
			id,
			variant: update.variant ?? before.variant,
			priority: update.priority ?? before.priority,
			dismissible: update.dismissible ?? before.dismissible,
			title: update.title ?? before.title,
			revision: before.revision + 1,
			ending: false
		})
	);
}

export function promiseMessage<Value>(message: ToastMessage<Value>, value: Value): ToastUpdate {
	const result = typeof message === "function" ? message(value) : message;
	return typeof result === "string" ? { title: result } : result;
}

/** How long a toast is shown; `null` until it is dismissed. */
export function effectiveDuration(record: ToastRecord, fallback: number | null): number | null {
	if (record.duration !== undefined) return record.duration;
	return record.variant === "error" || record.variant === "loading" ? null : fallback;
}

export interface StackEntry {
	/** 0 is in front. */
	index: number;
	/** Distance from the front toast while the stack is expanded. */
	offset: number;
	limited: boolean;
}

/** `newestFirst` without anchored toasts. Leaving toasts take no place. */
export function stackLayout(
	newestFirst: readonly ToastRecord[],
	heights: Readonly<Record<string, number>>,
	limit: number,
	gap: number
): { entries: Map<string, StackEntry>; height: number } {
	const entries = new Map<string, StackEntry>();
	let index = 0;
	let offset = 0;
	let height = 0;
	for (const record of newestFirst) {
		const limited = index >= limit;
		entries.set(record.id, { index, offset, limited });
		if (record.ending) continue;
		if (!limited) height = offset + (heights[record.id] ?? 0);
		offset += (heights[record.id] ?? 0) + gap;
		index++;
	}
	return { entries, height };
}

export interface Swipe {
	x: number;
	y: number;
	direction: ToastSwipeDirection | undefined;
}

/** The part of a drag that goes in one of the allowed directions. */
export function swipeOffset(dx: number, dy: number, allowed: readonly ToastSwipeDirection[]): Swipe {
	const distances: Record<ToastSwipeDirection, number> = { up: -dy, down: dy, left: -dx, right: dx };
	const direction = allowed.filter((candidate) => distances[candidate] > 0).sort((a, b) => distances[b] - distances[a])[0];
	if (!direction) return { x: 0, y: 0, direction };
	const horizontal = direction === "left" || direction === "right";
	return { x: horizontal ? dx : 0, y: horizontal ? 0 : dy, direction };
}

interface Box {
	x: number;
	y: number;
	width: number;
	height: number;
}

export interface AnchorPlacement {
	x: number;
	y: number;
	side: ToastSide;
	/** Where the arrow points, measured from the start of the edge. */
	arrow: number;
}

const OPPOSITE = { top: "bottom", bottom: "top", left: "right", right: "left" } as const;

const clamp = (value: number, low: number, high: number) => Math.min(Math.max(value, low), Math.max(low, high));

/** Where a toast of `size` goes next to `anchor` inside a viewport. */
export function placeByAnchor(
	anchor: Box,
	size: Omit<Box, "x" | "y">,
	viewport: Omit<Box, "x" | "y">,
	options: { side: ToastSide; align: ToastAlign; sideOffset: number; collisionPadding: number }
): AnchorPlacement {
	const { align, sideOffset, collisionPadding: padding } = options;
	const space = {
		top: anchor.y - sideOffset - padding,
		bottom: viewport.height - anchor.y - anchor.height - sideOffset - padding,
		left: anchor.x - sideOffset - padding,
		right: viewport.width - anchor.x - anchor.width - sideOffset - padding
	};

	let side = options.side;
	// A toast that fits on neither side of the element goes above or below it.
	if ((side === "left" || side === "right") && Math.max(space.left, space.right) < size.width) side = "top";
	const vertical = side === "top" || side === "bottom";
	const needed = vertical ? size.height : size.width;
	if (space[side] < needed && space[OPPOSITE[side]] > space[side]) side = OPPOSITE[side];

	const [start, length, own, room] = vertical
		? [anchor.x, anchor.width, size.width, viewport.width]
		: [anchor.y, anchor.height, size.height, viewport.height];
	const cross = clamp(
		{ start, center: start + (length - own) / 2, end: start + length - own }[align],
		padding,
		room - padding - own
	);
	const main = {
		top: anchor.y - sideOffset - size.height,
		bottom: anchor.y + anchor.height + sideOffset,
		left: anchor.x - sideOffset - size.width,
		right: anchor.x + anchor.width + sideOffset
	}[side];

	return {
		x: vertical ? cross : main,
		y: vertical ? main : cross,
		side,
		arrow: clamp(start + length / 2 - cross, 12, own - 12)
	};
}
