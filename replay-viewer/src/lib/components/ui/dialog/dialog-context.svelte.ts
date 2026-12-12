import { getContext, setContext } from "svelte";
import type { DialogOpenReason } from "./types.ts";

export interface DialogContext {
	readonly open: boolean;
	readonly modal: boolean;
	/** The dialog around this one. */
	readonly outer: DialogContext | undefined;
	/** 0 for a dialog that is not inside another one. */
	readonly depth: number;
	/** Open dialogs inside this one. */
	readonly nestedCount: number;
	readonly contentId: string;
	readonly titleId: string | undefined;
	readonly descriptionId: string | undefined;
	/** The trigger that was used last. */
	readonly trigger: HTMLElement | undefined;
	addTrigger(element: HTMLElement): () => void;
	useTrigger(element: HTMLElement): void;
	setContentId(id: string): void;
	addTitle(id: string): () => void;
	addDescription(id: string): () => void;
	/** Counts an open dialog inside this one until the returned function is called. */
	addNested(): () => void;
	setOpen(open: boolean, reason: DialogOpenReason): void;
	/** Reports a change that the consumer made to `open`. */
	synchronize(): void;
	completed(open: boolean): void;
}

const DIALOG_CONTEXT_KEY = Symbol("ReplayViewerDialog");

export function setDialogContext(context: DialogContext): void {
	setContext(DIALOG_CONTEXT_KEY, context);
}

export function findDialogContext(): DialogContext | undefined {
	return getContext<DialogContext | undefined>(DIALOG_CONTEXT_KEY);
}

export function getDialogContext(part: string): DialogContext {
	const context = findDialogContext();
	if (!context) throw new Error(`${part} must be rendered inside DialogRoot.`);
	return context;
}
