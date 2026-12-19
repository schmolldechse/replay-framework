import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes, HTMLInputAttributes, HTMLTextareaAttributes } from "svelte/elements";

export type InputState = "default" | "invalid" | "disabled";
export type InputType =
	"text" | "search" | "email" | "url" | "tel" | "password" | "number" | "date" | "time" | "datetime-local" | "file";
export type InputValue = string | number | null | undefined;
/** `record` sets the mono font for ids, packet names and other machine values. */
export type InputValueKind = "text" | "record";

/** What a `child` snippet receives: spread `props` onto the element it renders. */
export interface InputChildState {
	props: Record<string, unknown>;
}

interface PartProps {
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[InputChildState]>;
}

export interface InputRootProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id">, PartProps {
	id?: string;
	disabled?: boolean;
	readonly?: boolean;
	required?: boolean;
	invalid?: boolean;
	/** Set when an `InputDescription` is rendered, so the control refers to it. */
	hasDescription?: boolean;
	ref?: HTMLDivElement | null;
}

type ControlBase = Omit<HTMLInputAttributes, "children" | "class" | "type" | "value" | "files"> & {
	class?: ClassValue;
	child?: Snippet<[InputChildState]>;
	ref?: HTMLInputElement | null;
	"data-value-kind"?: InputValueKind;
};

export type InputControlProps = ControlBase &
	(
		| {
				type?: Exclude<InputType, "file">;
				value?: InputValue;
				onValueChange?: (value: InputValue) => void;
				onFilesChange?: never;
				dropLabel?: never;
		  }
		| {
				type: "file";
				value?: never;
				onValueChange?: never;
				onFilesChange?: (files: File[]) => void;
				/** The words next to the file button that say it takes a drop. */
				dropLabel?: string;
		  }
	);

export interface InputTextareaProps extends Omit<HTMLTextareaAttributes, "children" | "class" | "value"> {
	value?: string;
	onValueChange?: (value: string) => void;
	class?: ClassValue;
	child?: Snippet<[InputChildState]>;
	ref?: HTMLTextAreaElement | null;
	"data-value-kind"?: InputValueKind;
}

export interface InputDescriptionProps
	extends Omit<HTMLAttributes<HTMLParagraphElement>, "children" | "class" | "id">, PartProps {
	ref?: HTMLParagraphElement | null;
}

export type InputErrorProps = InputDescriptionProps;
