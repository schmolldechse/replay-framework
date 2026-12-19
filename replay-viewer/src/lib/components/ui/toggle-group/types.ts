import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes, HTMLButtonAttributes } from "svelte/elements";

export type ToggleGroupType = "single" | "multiple";
export type ToggleGroupOrientation = "horizontal" | "vertical";
export type ToggleGroupSize = "default" | "compact";
export type ToggleGroupSemanticRole = "group" | "toolbar";

/** A group of buttons says nothing about what they choose, so it needs a name. */
type AccessibleName =
	{ "aria-label": string; "aria-labelledby"?: string } | { "aria-label"?: string; "aria-labelledby": string };

type SelectionProps =
	| {
			type: "single";
			/** The pressed item; `undefined` while there is none. */
			value?: string;
			onValueChange?: (value: string | undefined) => void;
	  }
	| {
			type: "multiple";
			value?: string[];
			onValueChange?: (value: string[]) => void;
	  };

interface RootSharedProps extends Omit<
	HTMLAttributes<HTMLDivElement>,
	"aria-label" | "aria-labelledby" | "aria-orientation" | "children" | "class" | "role"
> {
	/** The last pressed item cannot be released. */
	selectionRequired?: boolean;
	disabled?: boolean;
	orientation?: ToggleGroupOrientation;
	/** The arrow keys continue at the other end. */
	loop?: boolean;
	/** One tab stop for the group; arrow keys move inside it. */
	rovingFocus?: boolean;
	semanticRole?: ToggleGroupSemanticRole;
	size?: ToggleGroupSize;
	class?: ClassValue;
	children?: Snippet;
	/** Renders your own element: spread `props` onto it. */
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: HTMLDivElement | null;
}

export type ToggleGroupRootProps = RootSharedProps & SelectionProps & AccessibleName;

export interface ToggleGroupItemState {
	pressed: boolean;
}

interface ItemSharedProps extends Omit<
	HTMLButtonAttributes,
	"aria-pressed" | "children" | "class" | "disabled" | "tabindex" | "value"
> {
	/** Identifies the item in the group's value; unique within the group. */
	value: string;
	disabled?: boolean;
	class?: ClassValue;
	children?: Snippet<[ToggleGroupItemState]>;
	/** Renders your own button: spread `props` onto it. */
	child?: Snippet<[ToggleGroupItemState & { props: Record<string, unknown> }]>;
	ref?: HTMLButtonElement | null;
}

/** An icon alone says nothing to a screen reader, so it needs a name. */
export type ToggleGroupItemProps = ItemSharedProps & ({ iconOnly?: false } | { iconOnly: true; "aria-label": string });

/** What the group knows about one of its items. */
export interface ToggleGroupEntry {
	value: string;
	disabled: boolean;
}
