import { getContext, setContext } from "svelte";
import type { SelectChangeSource, SelectSide, SelectState, SelectType, SelectValueState } from "./types.ts";

export interface SelectItemEntry {
	readonly value: string;
	readonly label: string;
	readonly textValue: string;
	readonly disabled: boolean;
	readonly element: HTMLElement;
}

/** What `onOpen` should highlight when nothing is selected. */
export type SelectEdge = "first" | "last";

export interface SelectContext {
	readonly type: SelectType;
	readonly open: boolean;
	readonly state: SelectState;
	readonly disabled: boolean;
	readonly required: boolean;
	readonly invalid: boolean;
	readonly hasDescription: boolean;
	readonly empty: boolean;
	readonly valueState: SelectValueState;
	readonly highlighted: string | undefined;
	readonly triggerId: string;
	readonly labelId: string;
	readonly valueId: string;
	readonly listboxId: string;
	readonly descriptionId: string;
	readonly errorId: string;
	readonly trigger: HTMLElement | undefined;
	readonly listbox: HTMLElement | undefined;
	setTrigger(element: HTMLElement | undefined): void;
	setListbox(element: HTMLElement | undefined): void;
	/** Returns the removal, for an attachment's cleanup. */
	add(entry: SelectItemEntry): () => void;
	isSelected(value: string): boolean;
	pick(value: string, source: SelectChangeSource): void;
	/** `id` is that of the item's element. */
	highlight(id: string | undefined): void;
	/** Highlights what a freshly opened list starts on, and scrolls to it. */
	startHighlight(): void;
	setOpen(open: boolean): void;
	/** The keys of the trigger and of the list. */
	keydown(event: KeyboardEvent): void;
	completed(open: boolean): void;
}

export interface SelectContentContext {
	readonly side: SelectSide;
	/** `undefined` centers the arrow. */
	readonly arrowOffset: number | undefined;
	readonly canScrollUp: boolean;
	readonly canScrollDown: boolean;
	setArrow(width: number, height: number): void;
	setScroll(up: boolean, down: boolean): void;
}

export interface SelectGroupContext {
	readonly labelId: string;
	setLabelled(labelled: boolean): void;
}

const SELECT_KEY = Symbol("ReplayViewerSelect");
const SELECT_CONTENT_KEY = Symbol("ReplayViewerSelectContent");
const SELECT_GROUP_KEY = Symbol("ReplayViewerSelectGroup");

export function setSelectContext(context: SelectContext): void {
	setContext(SELECT_KEY, context);
}

export function getSelectContext(part: string): SelectContext {
	const context = getContext<SelectContext | undefined>(SELECT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside SelectRoot.`);
	return context;
}

export function setSelectContentContext(context: SelectContentContext): void {
	setContext(SELECT_CONTENT_KEY, context);
}

export function getSelectContentContext(part: string): SelectContentContext {
	const context = getContext<SelectContentContext | undefined>(SELECT_CONTENT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside SelectContent.`);
	return context;
}

export function setSelectGroupContext(context: SelectGroupContext): void {
	setContext(SELECT_GROUP_KEY, context);
}

export function getSelectGroupContext(part: string): SelectGroupContext {
	const context = getContext<SelectGroupContext | undefined>(SELECT_GROUP_KEY);
	if (!context) throw new Error(`${part} must be rendered inside SelectGroup.`);
	return context;
}
