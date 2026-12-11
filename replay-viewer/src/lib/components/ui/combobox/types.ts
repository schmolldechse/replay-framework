import type { Snippet } from "svelte";
import type {
	ClassValue,
	HTMLAttributes,
	HTMLButtonAttributes,
	HTMLInputAttributes,
	HTMLLabelAttributes
} from "svelte/elements";

export type ComboboxType = "single" | "multiple";
/** What the user did to change the value. */
export type ComboboxChangeSource = "keyboard" | "pointer" | "reset";
export type ComboboxState = "default" | "invalid" | "disabled";
export type ComboboxSide = "top" | "right" | "bottom" | "left";
export type ComboboxAlign = "start" | "center" | "end";
export type ComboboxSticky = "partial" | "always";
export type ComboboxUpdateStrategy = "optimized" | "always";
export type ComboboxPositionStrategy = "fixed" | "absolute";
export type ComboboxCollisionPadding = number | Partial<Record<ComboboxSide, number>>;
export type ComboboxScrollAlignment = "nearest" | "center";
/** The `defer` values leave the event to a dialog or popover around the list. */
export type ComboboxDismissBehavior = "close" | "ignore" | "defer-otherwise-close" | "defer-otherwise-ignore";

/** Anything the list can be placed next to. */
export interface ComboboxMeasurable {
	getBoundingClientRect(): { x: number; y: number; width: number; height: number };
}

/** An option known before it is rendered, for the server and the tokens. */
export interface ComboboxEntry {
	value: string;
	label: string;
	disabled?: boolean;
}

export interface ComboboxItemState {
	selected: boolean;
	highlighted: boolean;
	disabled: boolean;
}

export interface ComboboxTokenState {
	value: string;
	label: string;
	remove: () => void;
}

/** What a `child` snippet receives: spread `props` onto the element it renders. */
export interface ComboboxChildState {
	props: Record<string, unknown>;
}

interface PartProps {
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[ComboboxChildState]>;
}

type SelectionProps =
	| {
			type: "single";
			/** The selected option; `undefined` while there is none. */
			value?: string;
			onValueChange?: (value: string | undefined, source: ComboboxChangeSource) => void;
			/** Selecting the selected option again clears it. */
			allowDeselect?: boolean;
	  }
	| {
			type: "multiple";
			value?: string[];
			onValueChange?: (value: string[], source: ComboboxChangeSource) => void;
			allowDeselect?: never;
	  };

interface RootSharedProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id">, PartProps {
	id?: string;
	open?: boolean;
	/** Called for changes made by the user, not when you set `open` yourself. */
	onOpenChange?: (open: boolean) => void;
	/** Called when the transition into the new state has ended. */
	onOpenChangeComplete?: (open: boolean) => void;
	/** What was typed. Filter the items with it: the combobox hides none itself. */
	inputValue?: string;
	onInputValueChange?: (inputValue: string) => void;
	items?: ComboboxEntry[];
	disabled?: boolean;
	readonly?: boolean;
	required?: boolean;
	invalid?: boolean;
	/** Set when a `ComboboxDescription` is rendered, so the input refers to it. */
	hasDescription?: boolean;
	name?: string;
	/** The arrow keys continue at the other end. */
	loop?: boolean;
	scrollAlignment?: ComboboxScrollAlignment;
	/** By default a single combobox closes and a multiple one stays open. */
	closeOnSelect?: boolean;
	ref?: HTMLDivElement | null;
}

export type ComboboxRootProps = RootSharedProps & SelectionProps;

export interface ComboboxLabelProps extends Omit<HTMLLabelAttributes, "children" | "class" | "for" | "id">, PartProps {
	ref?: HTMLLabelElement | null;
}

export interface ComboboxDescriptionProps
	extends Omit<HTMLAttributes<HTMLParagraphElement>, "children" | "class" | "id">, PartProps {
	ref?: HTMLParagraphElement | null;
}

export type ComboboxErrorProps = ComboboxDescriptionProps;

export interface ComboboxControlProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface ComboboxTokensProps {
	/** Names the button that removes a token. */
	removeLabel?: (label: string) => string;
	class?: ClassValue;
	/** One token, in place of the built-in one. */
	children?: Snippet<[ComboboxTokenState]>;
}

export interface ComboboxInputProps
	extends
		Omit<
			HTMLInputAttributes,
			| "children"
			| "class"
			| "disabled"
			| "id"
			| "readonly"
			| "role"
			| "value"
			| "defaultValue"
			| "aria-expanded"
			| "aria-controls"
			| "aria-activedescendant"
			| "aria-required"
			| "aria-invalid"
		>,
		PartProps {
	/** What a single combobox shows before anything is typed or selected. */
	defaultValue?: string;
	/** Empties the typed text when the selection is taken back. */
	clearOnDeselect?: boolean;
	ref?: HTMLInputElement | null;
}

export interface ComboboxTriggerProps
	extends
		Omit<HTMLButtonAttributes, "children" | "class" | "disabled" | "id" | "type" | "aria-expanded" | "aria-controls">,
		PartProps {
	ref?: HTMLButtonElement | null;
}

export interface ComboboxContentStaticProps extends Omit<
	HTMLAttributes<HTMLDivElement>,
	"children" | "class" | "id" | "popover" | "role"
> {
	preventScroll?: boolean;
	/** Dragging inside the list selects no text. */
	preventOverflowTextSelection?: boolean;
	onEscapeKeydown?: (event: KeyboardEvent) => void;
	escapeKeydownBehavior?: ComboboxDismissBehavior;
	onInteractOutside?: (event: PointerEvent) => void;
	onFocusOutside?: (event: FocusEvent) => void;
	interactOutsideBehavior?: ComboboxDismissBehavior;
	/** Stays shown while closed, for your own transitions through `child`. */
	forceMount?: boolean;
	/** Prevent the default to keep the focus where it is. */
	onOpenAutoFocus?: (event: Event) => void;
	/** Prevent the default to keep the focus off the input. */
	onCloseAutoFocus?: (event: Event) => void;
	/** Tab stays on the input until the list closes, instead of closing it. */
	trapFocus?: boolean;
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[ComboboxChildState & { open: boolean }]>;
	ref?: HTMLDivElement | null;
}

export interface ComboboxContentProps extends Omit<
	ComboboxContentStaticProps,
	"onOpenAutoFocus" | "onCloseAutoFocus" | "trapFocus"
> {
	side?: ComboboxSide;
	sideOffset?: number;
	align?: ComboboxAlign;
	alignOffset?: number;
	/** At least as wide as the control. */
	matchAnchorWidth?: boolean;
	/** Flips and shifts the list to keep it visible. */
	avoidCollisions?: boolean;
	collisionBoundary?: Element | null;
	collisionPadding?: ComboboxCollisionPadding;
	arrowPadding?: number;
	sticky?: ComboboxSticky;
	hideWhenDetached?: boolean;
	updatePositionStrategy?: ComboboxUpdateStrategy;
	strategy?: ComboboxPositionStrategy;
	/** An element, a selector or anything measurable instead of the control. */
	customAnchor?: string | HTMLElement | ComboboxMeasurable | null;
}

export interface ComboboxViewportProps
	extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id" | "role" | "tabindex">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface ComboboxEmptyProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface ComboboxScrollButtonProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class">, PartProps {
	/** Milliseconds before the step number `tick`. */
	delay?: (tick: number) => number;
	ref?: HTMLDivElement | null;
}

export interface ComboboxArrowProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class">, PartProps {
	width?: number;
	height?: number;
	ref?: HTMLSpanElement | null;
}

export interface ComboboxGroupProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "role">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface ComboboxGroupHeadingProps
	extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface ComboboxItemProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id" | "role"> {
	value: string;
	/** What the token or the input shows; the text of the item by default. */
	label?: string;
	disabled?: boolean;
	onHighlight?: () => void;
	onUnhighlight?: () => void;
	class?: ClassValue;
	children?: Snippet<[ComboboxItemState]>;
	child?: Snippet<[ComboboxChildState & ComboboxItemState]>;
	ref?: HTMLDivElement | null;
}
