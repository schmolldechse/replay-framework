import { getContext, setContext } from "svelte";
import type { TabsActivationMode, TabsEntry, TabsOrientation } from "./types.ts";

export interface TabsContext {
	readonly orientation: TabsOrientation;
	readonly activationMode: TabsActivationMode;
	readonly loop: boolean;
	readonly disabled: boolean;
	readonly selected: string | undefined;
	/** A trigger says its value while it is created, so that the server knows the first tab. */
	announce(value: string, disabled: boolean): void;
	report(tabs: TabsEntry[]): void;
	select(value: string): void;
	triggerId(value: string): string;
	panelId(value: string): string;
}

export interface TabsListContext {
	/** `undefined` leaves the trigger's own place in the tab order. */
	tabIndex(value: string): 0 | -1 | undefined;
}

const TABS_CONTEXT_KEY = Symbol("ReplayViewerTabs");
const TABS_LIST_CONTEXT_KEY = Symbol("ReplayViewerTabsList");

export function setTabsContext(context: TabsContext): void {
	setContext(TABS_CONTEXT_KEY, context);
}

export function getTabsContext(part: string): TabsContext {
	const context = getContext<TabsContext | undefined>(TABS_CONTEXT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside TabsRoot.`);
	return context;
}

export function setTabsListContext(context: TabsListContext): void {
	setContext(TABS_LIST_CONTEXT_KEY, context);
}

export function getTabsListContext(part: string): TabsListContext {
	const context = getContext<TabsListContext | undefined>(TABS_LIST_CONTEXT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside TabsList.`);
	return context;
}
