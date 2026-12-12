import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes, HTMLButtonAttributes } from "svelte/elements";

export type TabsOrientation = "horizontal" | "vertical";
export type TabsActivationMode = "automatic" | "manual";

export interface TabsState {
	selected: boolean;
}

/** What every part offers besides its element's attributes. */
interface PartProps<Element extends HTMLElement> {
	class?: ClassValue;
	ref?: Element | null;
}

type ChildProps = { props: Record<string, unknown> };

export interface TabsRootProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class">, PartProps<HTMLDivElement> {
	/** The selected tab. Without a usable one, the first enabled tab is shown. */
	value?: string;
	onValueChange?: (value: string) => void;
	orientation?: TabsOrientation;
	/** `automatic` selects a tab as it is focused, `manual` on Space, Enter or click. */
	activationMode?: TabsActivationMode;
	/** The arrow keys continue at the other end. */
	loop?: boolean;
	disabled?: boolean;
	children?: Snippet;
	/** Renders your own element: spread `props` onto it. */
	child?: Snippet<[ChildProps]>;
}

interface ListSharedProps
	extends
		Omit<HTMLAttributes<HTMLDivElement>, "aria-label" | "aria-labelledby" | "aria-orientation" | "children" | "class" | "role">,
		PartProps<HTMLDivElement> {
	children?: Snippet;
	child?: Snippet<[ChildProps]>;
}

/** A tab list says nothing about what its tabs belong to, so it needs a name. */
export type TabsListProps = ListSharedProps &
	({ "aria-label": string; "aria-labelledby"?: string } | { "aria-label"?: string; "aria-labelledby": string });

interface TriggerSharedProps
	extends
		Omit<
			HTMLButtonAttributes,
			"aria-controls" | "aria-selected" | "children" | "class" | "disabled" | "id" | "role" | "tabindex" | "value"
		>,
		PartProps<HTMLButtonElement> {
	/** Pairs the tab with the panel of the same value. */
	value: string;
	disabled?: boolean;
	/** Text, an icon or both. */
	children?: Snippet<[TabsState]>;
	/** Renders your own button: spread `props` onto it. */
	child?: Snippet<[TabsState & ChildProps]>;
}

/** An icon alone says nothing to a screen reader, so it needs a name. */
export type TabsTriggerProps = TriggerSharedProps & ({ iconOnly?: false } | { iconOnly: true; "aria-label": string });

export interface TabsPanelProps
	extends
		Omit<HTMLAttributes<HTMLDivElement>, "aria-labelledby" | "children" | "class" | "hidden" | "id" | "role">,
		PartProps<HTMLDivElement> {
	value: string;
	/** Keeps the content in the document while the panel is hidden. */
	forceMount?: boolean;
	children?: Snippet<[TabsState]>;
	child?: Snippet<[TabsState & ChildProps]>;
}

/** What the root knows about one of its tabs. */
export interface TabsEntry {
	value: string;
	disabled: boolean;
}
