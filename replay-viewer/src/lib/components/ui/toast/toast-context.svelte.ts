import { getContext, setContext } from "svelte";
import type { StackEntry } from "./helpers.ts";
import type { ToastController, ToastPosition, ToastRecord } from "./types.ts";

export interface ToastProviderContext {
	readonly controller: ToastController;
	readonly limit: number;
	readonly defaultDuration: number | null;
	readonly label: string;
	/** The pointer or the focus is on the toasts. */
	readonly expanded: boolean;
	/** No time runs. */
	readonly paused: boolean;
	setHovered(hovered: boolean): void;
	setFocused(focused: boolean): void;
	setPageHidden(hidden: boolean): void;
	/** A modal dialog keeps the toasts from being used. */
	setBlocked(blocked: boolean): void;
}

export interface ToastViewportContext {
	readonly position: ToastPosition;
	/** The height of the front toast. */
	readonly frontHeight: number | undefined;
	entry(id: string): StackEntry | undefined;
	height(id: string): number | undefined;
	setHeight(id: string, height: number | undefined): void;
	/** Moves the focus on when its toast leaves. */
	passFocus(from: HTMLElement): void;
}

export interface ToastItemContext {
	readonly toast: ToastRecord;
	readonly titleId: string;
	readonly descriptionId: string;
	dismiss(): void;
	addTitle(id: string): () => void;
	addDescription(id: string): () => void;
}

export interface ToastPositionerContext {
	readonly side: string;
	readonly arrow: number | undefined;
}

const PROVIDER_KEY = Symbol("ReplayViewerToastProvider");
const VIEWPORT_KEY = Symbol("ReplayViewerToastViewport");
const ITEM_KEY = Symbol("ReplayViewerToast");
const POSITIONER_KEY = Symbol("ReplayViewerToastPositioner");

function required<T>(key: symbol, part: string, parent: string): T {
	const context = getContext<T | undefined>(key);
	if (!context) throw new Error(`${part} must be rendered inside ${parent}.`);
	return context;
}

export const setToastProviderContext = (context: ToastProviderContext) => void setContext(PROVIDER_KEY, context);
export const getToastProviderContext = (part: string) => required<ToastProviderContext>(PROVIDER_KEY, part, "ToastProvider");

export const setToastViewportContext = (context: ToastViewportContext) => void setContext(VIEWPORT_KEY, context);
export const getToastViewportContext = (part: string) => required<ToastViewportContext>(VIEWPORT_KEY, part, "ToastViewport");

export const setToastItemContext = (context: ToastItemContext) => void setContext(ITEM_KEY, context);
export const getToastItemContext = (part: string) => required<ToastItemContext>(ITEM_KEY, part, "ToastRoot");

export const setToastPositionerContext = (context: ToastPositionerContext) => void setContext(POSITIONER_KEY, context);
export const findToastPositionerContext = () => getContext<ToastPositionerContext | undefined>(POSITIONER_KEY);
export const getToastPositionerContext = (part: string) =>
	required<ToastPositionerContext>(POSITIONER_KEY, part, "ToastPositioner");

/** The controller of the surrounding `ToastProvider`. Call it while a component is created. */
export function getToastController(): ToastController {
	return getToastProviderContext("getToastController()").controller;
}
