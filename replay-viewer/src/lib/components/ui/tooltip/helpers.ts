import type { TooltipAlign, TooltipCollisionPadding, TooltipDismissBehavior, TooltipSide, TooltipSticky } from "./types.ts";

export interface Rect {
	x: number;
	y: number;
	width: number;
	height: number;
}

export interface PlacementOptions {
	side: TooltipSide;
	sideOffset: number;
	align: TooltipAlign;
	alignOffset: number;
	avoidCollisions: boolean;
	collisionPadding: TooltipCollisionPadding;
	arrowPadding: number;
	sticky: TooltipSticky;
	arrow: { width: number; height: number };
}

export interface Placement {
	x: number;
	y: number;
	side: TooltipSide;
	align: TooltipAlign;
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

/** Where content of `size` goes next to `anchor`, both in the coordinates of `boundary`. */
export function computePlacement(anchor: Rect, size: Omit<Rect, "x" | "y">, boundary: Rect, options: PlacementOptions) {
	const { sideOffset, align, alignOffset, avoidCollisions, collisionPadding, arrowPadding, sticky, arrow } = options;
	const pad = (side: TooltipSide) => (typeof collisionPadding === "number" ? collisionPadding : (collisionPadding[side] ?? 0));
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

	// Along the side, the content is aligned with the anchor and then shifted.
	const [start, length, own, low, high] = vertical
		? [anchor.x, anchor.width, size.width, edge.left, edge.right]
		: [anchor.y, anchor.height, size.height, edge.top, edge.bottom];
	let cross = {
		start: start + alignOffset,
		center: start + (length - own) / 2 + alignOffset,
		end: start + length - own - alignOffset
	}[align];
	if (avoidCollisions) {
		cross = clamp(cross, low, high - own);
		// `partial` lets the content leave together with its anchor.
		if (sticky === "partial") cross = clamp(cross, start - own, start + length);
	}

	const main = {
		top: anchor.y - distance - size.height,
		bottom: anchor.y + anchor.height + distance,
		left: anchor.x - distance - size.width,
		right: anchor.x + anchor.width + distance
	}[side];

	const arrowOffset = clamp(start + length / 2 - cross - arrow.width / 2, arrowPadding, own - arrow.width - arrowPadding);
	const tip = arrowOffset + arrow.width / 2;
	const origin = {
		top: [tip, size.height + arrow.height],
		bottom: [tip, -arrow.height],
		left: [size.width + arrow.height, tip],
		right: [-arrow.height, tip]
	}[side];

	const placement: Placement = {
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
	return placement;
}

/** `nested`: there is a layer around the tooltip that a `defer` value leaves the event to. */
export function shouldDismiss(behavior: TooltipDismissBehavior, nested: boolean): boolean {
	return behavior === "close" || (behavior === "defer-otherwise-close" && !nested);
}
