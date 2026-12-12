import { getContext, setContext } from "svelte";
import type { ToggleGroupOrientation } from "./types.ts";

export interface ToggleGroupContext {
	readonly disabled: boolean;
	readonly orientation: ToggleGroupOrientation;
	isPressed(item: string): boolean;
	/** `undefined` leaves the item's own place in the tab order. */
	tabIndex(item: string): 0 | -1 | undefined;
	toggle(item: string): void;
}

const TOGGLE_GROUP_CONTEXT_KEY = Symbol("ReplayViewerToggleGroup");

export function setToggleGroupContext(context: ToggleGroupContext): void {
	setContext(TOGGLE_GROUP_CONTEXT_KEY, context);
}

export function getToggleGroupContext(part: string): ToggleGroupContext {
	const context = getContext<ToggleGroupContext | undefined>(TOGGLE_GROUP_CONTEXT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside ToggleGroupRoot.`);
	return context;
}
