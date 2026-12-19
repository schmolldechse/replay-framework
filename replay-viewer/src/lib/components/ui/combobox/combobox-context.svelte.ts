import { getContext, setContext } from "svelte";
import type { ComboboxChangeSource, ComboboxSide, ComboboxState, ComboboxType } from "./types.ts";

export interface ComboboxItemEntry {
	readonly value: string;
	readonly label: string;
	readonly disabled: boolean;
	readonly element: HTMLElement;
}

export interface ComboboxContext {
	readonly type: ComboboxType;
	readonly open: boolean;
	readonly state: ComboboxState;
	readonly disabled: boolean;
	readonly readonly: boolean;
	readonly required: boolean;
	readonly invalid: boolean;
	readonly hasDescription: boolean;
	/** The selected values with their labels, in the order they are held. */
	readonly selection: { value: string; label: string }[];
	/** How many items are rendered. */
	readonly count: number;
	/** What the input shows: the typed text, else the label of a single value. */
	readonly text: string | undefined;
	readonly highlighted: string | undefined;
	readonly inputId: string;
	readonly labelId: string;
	readonly listboxId: string;
	readonly descriptionId: string;
	readonly errorId: string;
	/** What the list is placed under. */
	readonly anchor: HTMLElement | undefined;
	readonly input: HTMLInputElement | undefined;
	readonly trigger: HTMLElement | undefined;
	readonly listbox: HTMLElement | undefined;
	setControl(element: HTMLElement | undefined): void;
	setInput(element: HTMLInputElement | undefined): void;
	setTrigger(element: HTMLElement | undefined): void;
	setListbox(element: HTMLElement | undefined): void;
	/** Returns the removal, for an attachment's cleanup. */
	add(entry: ComboboxItemEntry): () => void;
	isSelected(value: string): boolean;
	pick(value: string, source: ComboboxChangeSource): void;
	remove(value: string, source: ComboboxChangeSource): void;
	/** The user typed. */
	write(text: string): void;
	/** Empties the typed text when a value is taken back. */
	setClearOnDeselect(clear: boolean): void;
	/** `id` is that of the item's element. */
	highlight(id: string | undefined): void;
	/** Highlights what a freshly opened list starts on, and scrolls to it. */
	startHighlight(): void;
	setOpen(open: boolean): void;
	/** The keys of the input. */
	keydown(event: KeyboardEvent): void;
	/** The list closed, whoever closed it. */
	closed(): void;
	completed(open: boolean): void;
}

export interface ComboboxContentContext {
	readonly side: ComboboxSide;
	/** `undefined` centers the arrow. */
	readonly arrowOffset: number | undefined;
	readonly canScrollUp: boolean;
	readonly canScrollDown: boolean;
	setArrow(width: number, height: number): void;
	setScroll(up: boolean, down: boolean): void;
}

export interface ComboboxGroupContext {
	readonly labelId: string;
	setLabelled(labelled: boolean): void;
}

const COMBOBOX_KEY = Symbol("ReplayViewerCombobox");
const COMBOBOX_CONTENT_KEY = Symbol("ReplayViewerComboboxContent");
const COMBOBOX_GROUP_KEY = Symbol("ReplayViewerComboboxGroup");

export function setComboboxContext(context: ComboboxContext): void {
	setContext(COMBOBOX_KEY, context);
}

export function getComboboxContext(part: string): ComboboxContext {
	const context = getContext<ComboboxContext | undefined>(COMBOBOX_KEY);
	if (!context) throw new Error(`${part} must be rendered inside ComboboxRoot.`);
	return context;
}

export function setComboboxContentContext(context: ComboboxContentContext): void {
	setContext(COMBOBOX_CONTENT_KEY, context);
}

export function getComboboxContentContext(part: string): ComboboxContentContext {
	const context = getContext<ComboboxContentContext | undefined>(COMBOBOX_CONTENT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside ComboboxContent.`);
	return context;
}

export function setComboboxGroupContext(context: ComboboxGroupContext): void {
	setContext(COMBOBOX_GROUP_KEY, context);
}

export function getComboboxGroupContext(part: string): ComboboxGroupContext {
	const context = getContext<ComboboxGroupContext | undefined>(COMBOBOX_GROUP_KEY);
	if (!context) throw new Error(`${part} must be rendered inside ComboboxGroup.`);
	return context;
}
