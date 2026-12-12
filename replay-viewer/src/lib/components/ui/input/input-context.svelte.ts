import { getContext, setContext } from "svelte";

export interface InputContext {
	readonly descriptionId: string;
	readonly errorId: string;
	readonly disabled: boolean;
	readonly readonly: boolean;
	readonly required: boolean;
	readonly invalid: boolean;
	readonly hasDescription: boolean;
}

const INPUT_CONTEXT_KEY = Symbol("ReplayViewerInput");

export function setInputContext(context: InputContext): void {
	setContext(INPUT_CONTEXT_KEY, context);
}

/** For the controls, which also work on their own. */
export function findInputContext(): InputContext | undefined {
	return getContext<InputContext | undefined>(INPUT_CONTEXT_KEY);
}

/** For the parts that mean nothing without a field around them. */
export function getInputContext(part: string): InputContext {
	const context = findInputContext();
	if (!context) throw new Error(`${part} must be rendered inside InputRoot.`);
	return context;
}
