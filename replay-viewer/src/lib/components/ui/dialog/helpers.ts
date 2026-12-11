import type { DialogAlign, DialogDismissBehavior, DialogSide } from "./types.ts";

/**
 * Which layer a key or press dismisses. `behaviors` is the stack of open
 * dialogs, the topmost last; a `defer` value leaves the event to the one below.
 */
export function dismissedLayer(behaviors: DialogDismissBehavior[]): number | undefined {
	for (let index = behaviors.length - 1; index >= 0; index--) {
		const behavior = behaviors[index]!;
		if (behavior === "close") return index;
		if (behavior === "ignore") return undefined;
		if (index === 0) return behavior === "defer-otherwise-close" ? index : undefined;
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
	side: DialogSide;
	align: DialogAlign;
	sideOffset: number;
	collisionPadding: number;
}

export interface Placement {
	x: number;
	y: number;
	side: DialogSide;
	/** The room on that side; a higher dialog scrolls inside it. */
	maxHeight: number;
}

const OPPOSITE = { top: "bottom", bottom: "top", left: "right", right: "left" } as const;

const clamp = (value: number, low: number, high: number) => Math.min(Math.max(value, low), Math.max(low, high));

/** Where a dialog of `size` goes next to `anchor` inside a viewport. */
export function computePlacement(
	anchor: Rect,
	size: Omit<Rect, "x" | "y">,
	viewport: Omit<Rect, "x" | "y">,
	options: PlacementOptions
): Placement {
	const { align, sideOffset, collisionPadding: padding } = options;
	const space = {
		top: anchor.y - sideOffset - padding,
		bottom: viewport.height - anchor.y - anchor.height - sideOffset - padding,
		left: anchor.x - sideOffset - padding,
		right: viewport.width - anchor.x - anchor.width - sideOffset - padding
	};

	let side = options.side;
	// A dialog that fits on neither side of the trigger goes above or below it.
	if ((side === "left" || side === "right") && Math.max(space.left, space.right) < size.width) side = "bottom";
	const vertical = side === "top" || side === "bottom";
	const needed = vertical ? size.height : size.width;
	if (space[side] < needed && space[OPPOSITE[side]] > space[side]) side = OPPOSITE[side];

	const maxHeight = Math.max(0, vertical ? space[side] : viewport.height - 2 * padding);
	const height = Math.min(size.height, maxHeight);

	const [start, length, own, room] = vertical
		? [anchor.x, anchor.width, size.width, viewport.width]
		: [anchor.y, anchor.height, height, viewport.height];
	const cross = clamp(
		{ start, center: start + (length - own) / 2, end: start + length - own }[align],
		padding,
		room - padding - own
	);
	const main = {
		top: anchor.y - sideOffset - height,
		bottom: anchor.y + anchor.height + sideOffset,
		left: anchor.x - sideOffset - size.width,
		right: anchor.x + anchor.width + sideOffset
	}[side];

	return { x: vertical ? cross : main, y: vertical ? main : cross, side, maxHeight };
}
