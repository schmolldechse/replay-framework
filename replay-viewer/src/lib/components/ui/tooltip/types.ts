import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes, HTMLButtonAttributes } from "svelte/elements";
import type { TooltipTether } from "./tooltip-tether.svelte.ts";

export type TooltipState = "delayed-open" | "instant-open" | "closed";
export type TooltipSide = "top" | "right" | "bottom" | "left";
export type TooltipAlign = "start" | "center" | "end";
export type TooltipSticky = "partial" | "always";
export type TooltipUpdateStrategy = "optimized" | "always";
export type TooltipPositionStrategy = "fixed" | "absolute";
export type TooltipCollisionPadding = number | Partial<Record<TooltipSide, number>>;
/** The `defer` values leave the event to a dialog or popover around the tooltip. */
export type TooltipDismissBehavior = "close" | "ignore" | "defer-otherwise-close" | "defer-otherwise-ignore";

/** Anything a tooltip can be placed next to. */
export interface TooltipMeasurable {
	getBoundingClientRect(): { x: number; y: number; width: number; height: number };
}

/** Set on the provider for all tooltips below it, or on a root for one. */
export interface TooltipOptions {
	/** Milliseconds the pointer rests on a trigger before the tooltip opens. */
	delayDuration?: number;
	disabled?: boolean;
	/** The tooltip closes as the pointer leaves the trigger, even towards the content. */
	disableHoverableContent?: boolean;
	disableCloseOnTriggerClick?: boolean;
	/** Only focus from the keyboard opens the tooltip. */
	ignoreNonKeyboardFocus?: boolean;
}

export interface TooltipProviderProps extends TooltipOptions {
	/** For this long after one tooltip closed, the next one opens at once. */
	skipDelayDuration?: number;
	children?: Snippet;
}

export interface TooltipRootProps<Payload> extends TooltipOptions {
	open?: boolean;
	/** Called for changes made by the user, not when you set `open` yourself. */
	onOpenChange?: (open: boolean) => void;
	/** Called when the transition into the new state has ended. */
	onOpenChangeComplete?: (open: boolean) => void;
	/** The trigger the tooltip belongs to. */
	triggerId?: string | null;
	/** Connects triggers that are not inside this root, see `createTether`. */
	tether?: TooltipTether<Payload>;
	children?: Snippet<[{ open: boolean; payload: Payload | undefined }]>;
}

export interface TooltipTriggerProps<Payload> extends Omit<HTMLButtonAttributes, "children" | "class" | "disabled"> {
	/** No tooltip from this trigger; the button itself stays usable. */
	disabled?: boolean;
	payload?: Payload;
	tether?: TooltipTether<Payload>;
	class?: ClassValue;
	children?: Snippet;
	/** Renders your own button: spread `props` onto it. */
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: HTMLButtonElement | null;
}

export interface TooltipContentStaticProps extends Omit<
	HTMLAttributes<HTMLDivElement>,
	"children" | "class" | "id" | "popover" | "role"
> {
	onEscapeKeydown?: (event: KeyboardEvent) => void;
	escapeKeydownBehavior?: TooltipDismissBehavior;
	onInteractOutside?: (event: PointerEvent) => void;
	onFocusOutside?: (event: FocusEvent) => void;
	interactOutsideBehavior?: TooltipDismissBehavior;
	/** Keeps the element in the document while closed, for your own transitions. */
	forceMount?: boolean;
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[{ props: Record<string, unknown>; open: boolean }]>;
	ref?: HTMLDivElement | null;
}

export interface TooltipContentProps extends TooltipContentStaticProps {
	side?: TooltipSide;
	sideOffset?: number;
	align?: TooltipAlign;
	alignOffset?: number;
	/** Flips and shifts the content to keep it visible. */
	avoidCollisions?: boolean;
	collisionBoundary?: Element | null;
	collisionPadding?: TooltipCollisionPadding;
	arrowPadding?: number;
	sticky?: TooltipSticky;
	hideWhenDetached?: boolean;
	updatePositionStrategy?: TooltipUpdateStrategy;
	strategy?: TooltipPositionStrategy;
	/** An element, a selector or anything measurable instead of the trigger. */
	customAnchor?: string | HTMLElement | TooltipMeasurable | null;
}

export interface TooltipArrowProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class"> {
	width?: number;
	height?: number;
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: HTMLSpanElement | null;
}
