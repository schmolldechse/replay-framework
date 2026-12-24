import { getContext, setContext } from "svelte";

export interface CheckboxGroupContext {
	readonly value: readonly string[];
	readonly disabled: boolean;
	readonly readonly: boolean;
	readonly required: boolean;
	readonly name: string | undefined;
	setItem(item: string, checked: boolean): void;
	/** The label registers its id with the group and removes it when it is destroyed. */
	setLabel(id: string | undefined): void;
}

const CHECKBOX_GROUP_CONTEXT_KEY = Symbol("ReplayViewerCheckboxGroup");

export function setCheckboxGroupContext(context: CheckboxGroupContext): void {
	setContext(CHECKBOX_GROUP_CONTEXT_KEY, context);
}

/** For the checkbox, which also works on its own. */
export function findCheckboxGroupContext(): CheckboxGroupContext | undefined {
	return getContext<CheckboxGroupContext | undefined>(CHECKBOX_GROUP_CONTEXT_KEY);
}

export function getCheckboxGroupContext(part: string): CheckboxGroupContext {
	const context = findCheckboxGroupContext();
	if (!context) throw new Error(`${part} must be rendered inside CheckboxGroup.`);
	return context;
}
