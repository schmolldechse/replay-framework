import { getContext, setContext } from "svelte";
import type { TooltipTether } from "./tooltip-tether.svelte.ts";
import type { TooltipOptions, TooltipSide, TooltipState } from "./types.ts";

export interface TooltipProviderContext {
	readonly options: Required<TooltipOptions>;
	/** A tooltip is open or was just now: the next one need not wait. */
	skipping(): boolean;
	/** Closes whichever other tooltip is open. */
	activate(close: () => void): void;
	deactivate(close: () => void): void;
}

export interface TooltipRootContext {
	readonly tether: TooltipTether<unknown>;
	readonly provider: TooltipProviderContext;
	readonly open: boolean;
	readonly state: TooltipState;
	readonly contentId: string;
	/** The element of the trigger the tooltip belongs to. */
	readonly anchor: HTMLElement | undefined;
	readonly hoverable: boolean;
	/** The pointer is over the content. */
	hold(): void;
	leave(): void;
	dismiss(): void;
	completed(open: boolean): void;
}

export interface TooltipContentContext {
	readonly side: TooltipSide;
	/** `undefined` centers the arrow. */
	readonly arrowOffset: number | undefined;
	setArrow(width: number, height: number): void;
}

const TOOLTIP_PROVIDER_KEY = Symbol("ReplayViewerTooltipProvider");
const TOOLTIP_ROOT_KEY = Symbol("ReplayViewerTooltipRoot");
const TOOLTIP_CONTENT_KEY = Symbol("ReplayViewerTooltipContent");

export function setTooltipProviderContext(context: TooltipProviderContext): void {
	setContext(TOOLTIP_PROVIDER_KEY, context);
}

export function getTooltipProviderContext(part: string): TooltipProviderContext {
	const context = getContext<TooltipProviderContext | undefined>(TOOLTIP_PROVIDER_KEY);
	if (!context) throw new Error(`${part} must be rendered inside TooltipProvider.`);
	return context;
}

export function setTooltipRootContext(context: TooltipRootContext): void {
	setContext(TOOLTIP_ROOT_KEY, context);
}

/** For the trigger, which may instead be tethered to a root elsewhere. */
export function findTooltipRootContext(): TooltipRootContext | undefined {
	return getContext<TooltipRootContext | undefined>(TOOLTIP_ROOT_KEY);
}

export function getTooltipRootContext(part: string): TooltipRootContext {
	const context = findTooltipRootContext();
	if (!context) throw new Error(`${part} must be rendered inside TooltipRoot.`);
	return context;
}

export function setTooltipContentContext(context: TooltipContentContext): void {
	setContext(TOOLTIP_CONTENT_KEY, context);
}

export function getTooltipContentContext(part: string): TooltipContentContext {
	const context = getContext<TooltipContentContext | undefined>(TOOLTIP_CONTENT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside TooltipContent.`);
	return context;
}
