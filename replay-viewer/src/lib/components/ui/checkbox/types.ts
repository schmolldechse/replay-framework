import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes, HTMLButtonAttributes } from "svelte/elements";

export type CheckboxState = "checked" | "unchecked" | "indeterminate";

export interface CheckboxSnippetState {
	checked: boolean;
	indeterminate: boolean;
}

export interface CheckboxRootProps extends Omit<
	HTMLButtonAttributes,
	"children" | "class" | "type" | "value" | "name" | "form" | "disabled"
> {
	checked?: boolean;
	indeterminate?: boolean;
	onCheckedChange?: (checked: boolean) => void;
	onIndeterminateChange?: (indeterminate: boolean) => void;
	disabled?: boolean;
	readonly?: boolean;
	required?: boolean;
	/** With a name the checkbox takes part in forms. */
	name?: string;
	form?: string;
	/** What a form submits, and what identifies the checkbox in a group. */
	value?: string;
	class?: ClassValue;
	/** Replaces the mark inside the box. */
	children?: Snippet<[CheckboxSnippetState]>;
	/** Renders your own element: spread `props` onto it. */
	child?: Snippet<[CheckboxSnippetState & { props: Record<string, unknown> }]>;
	ref?: HTMLButtonElement | null;
}

export interface CheckboxGroupProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class"> {
	value?: string[];
	onValueChange?: (value: string[]) => void;
	disabled?: boolean;
	readonly?: boolean;
	/** At least one checkbox of the group has to be checked. */
	required?: boolean;
	name?: string;
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: HTMLDivElement | null;
}

export interface CheckboxGroupLabelProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class" | "id"> {
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: HTMLSpanElement | null;
}
