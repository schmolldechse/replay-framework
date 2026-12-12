import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes, HTMLButtonAttributes, HTMLLabelAttributes } from "svelte/elements";

export type SelectType = "single" | "multiple";
/** What the user did to change the value. */
export type SelectChangeSource = "keyboard" | "pointer" | "autofill" | "reset";
export type SelectState = "default" | "invalid" | "disabled";
export type SelectSide = "top" | "right" | "bottom" | "left";
export type SelectAlign = "start" | "center" | "end";
export type SelectSticky = "partial" | "always";
export type SelectUpdateStrategy = "optimized" | "always";
export type SelectPositionStrategy = "fixed" | "absolute";
export type SelectCollisionPadding = number | Partial<Record<SelectSide, number>>;
export type SelectScrollAlignment = "nearest" | "center";
/** The `defer` values leave the event to a dialog or popover around the list. */
export type SelectDismissBehavior = "close" | "ignore" | "defer-otherwise-close" | "defer-otherwise-ignore";

/** Anything the list can be placed next to. */
export interface SelectMeasurable {
	getBoundingClientRect(): { x: number; y: number; width: number; height: number };
}

/** An option known before it is rendered, for the server and the form. */
export interface SelectEntry {
	value: string;
	label: string;
	disabled?: boolean;
}

export interface SelectValueState {
	value: string | string[] | undefined;
	/** The labels of what is selected, in the order of the options. */
	labels: string[];
	placeholder: boolean;
}

export interface SelectItemState {
	selected: boolean;
	highlighted: boolean;
	disabled: boolean;
}

/** What a `child` snippet receives: spread `props` onto the element it renders. */
export interface SelectChildState {
	props: Record<string, unknown>;
}

interface PartProps {
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[SelectChildState]>;
}

type SelectionProps =
	| {
			type: "single";
			/** The selected option; `undefined` while there is none. */
			value?: string;
			onValueChange?: (value: string | undefined, source: SelectChangeSource) => void;
			/** Selecting the selected option again clears it. */
			allowDeselect?: boolean;
	  }
	| {
			type: "multiple";
			value?: string[];
			onValueChange?: (value: string[], source: SelectChangeSource) => void;
			allowDeselect?: never;
	  };

interface RootSharedProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id">, PartProps {
	id?: string;
	open?: boolean;
	/** Called for changes made by the user, not when you set `open` yourself. */
	onOpenChange?: (open: boolean) => void;
	/** Called when the transition into the new state has ended. */
	onOpenChangeComplete?: (open: boolean) => void;
	items?: SelectEntry[];
	disabled?: boolean;
	required?: boolean;
	invalid?: boolean;
	/** Set when a `SelectDescription` is rendered, so the trigger refers to it. */
	hasDescription?: boolean;
	name?: string;
	autocomplete?: HTMLSelectElement["autocomplete"];
	/** The arrow keys continue at the other end. */
	loop?: boolean;
	/** Typing jumps to a matching option. */
	typeahead?: boolean;
	scrollAlignment?: SelectScrollAlignment;
	/** By default a single select closes and a multiple select stays open. */
	closeOnSelect?: boolean;
	ref?: HTMLDivElement | null;
}

export type SelectRootProps = RootSharedProps & SelectionProps;

export interface SelectLabelProps extends Omit<HTMLLabelAttributes, "children" | "class" | "for" | "id">, PartProps {
	ref?: HTMLLabelElement | null;
}

export interface SelectDescriptionProps
	extends Omit<HTMLAttributes<HTMLParagraphElement>, "children" | "class" | "id">, PartProps {
	ref?: HTMLParagraphElement | null;
}

export type SelectErrorProps = SelectDescriptionProps;

export interface SelectTriggerProps
	extends
		Omit<
			HTMLButtonAttributes,
			| "children"
			| "class"
			| "disabled"
			| "id"
			| "role"
			| "type"
			| "aria-haspopup"
			| "aria-expanded"
			| "aria-controls"
			| "aria-required"
			| "aria-invalid"
		>,
		PartProps {
	ref?: HTMLButtonElement | null;
}

export interface SelectValueProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class" | "id"> {
	placeholder?: string;
	class?: ClassValue;
	children?: Snippet<[SelectValueState]>;
	child?: Snippet<[SelectChildState & SelectValueState]>;
	ref?: HTMLSpanElement | null;
}

export interface SelectContentStaticProps extends Omit<
	HTMLAttributes<HTMLDivElement>,
	"children" | "class" | "id" | "popover" | "role"
> {
	preventScroll?: boolean;
	/** Dragging inside the list selects no text. */
	preventOverflowTextSelection?: boolean;
	onEscapeKeydown?: (event: KeyboardEvent) => void;
	escapeKeydownBehavior?: SelectDismissBehavior;
	onInteractOutside?: (event: PointerEvent) => void;
	onFocusOutside?: (event: FocusEvent) => void;
	interactOutsideBehavior?: SelectDismissBehavior;
	/** Stays shown while closed, for your own transitions through `child`. */
	forceMount?: boolean;
	/** Prevent the default to keep the focus where it is. */
	onOpenAutoFocus?: (event: Event) => void;
	/** Prevent the default to keep the focus off the trigger. */
	onCloseAutoFocus?: (event: Event) => void;
	/** Tab stays in the list until it closes, instead of closing it. */
	trapFocus?: boolean;
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[SelectChildState & { open: boolean }]>;
	ref?: HTMLDivElement | null;
}

export interface SelectContentProps extends Omit<
	SelectContentStaticProps,
	"onOpenAutoFocus" | "onCloseAutoFocus" | "trapFocus"
> {
	side?: SelectSide;
	sideOffset?: number;
	align?: SelectAlign;
	alignOffset?: number;
	/** At least as wide as the trigger. */
	matchTriggerWidth?: boolean;
	/** Flips and shifts the list to keep it visible. */
	avoidCollisions?: boolean;
	collisionBoundary?: Element | null;
	collisionPadding?: SelectCollisionPadding;
	arrowPadding?: number;
	sticky?: SelectSticky;
	hideWhenDetached?: boolean;
	updatePositionStrategy?: SelectUpdateStrategy;
	strategy?: SelectPositionStrategy;
	/** An element, a selector or anything measurable instead of the trigger. */
	customAnchor?: string | HTMLElement | SelectMeasurable | null;
}

export interface SelectViewportProps
	extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id" | "role" | "tabindex">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface SelectScrollButtonProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class">, PartProps {
	/** Milliseconds before the step number `tick`. */
	delay?: (tick: number) => number;
	ref?: HTMLDivElement | null;
}

export interface SelectArrowProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class">, PartProps {
	width?: number;
	height?: number;
	ref?: HTMLSpanElement | null;
}

export interface SelectGroupProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "role">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface SelectGroupLabelProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface SelectSeparatorProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class">, PartProps {
	ref?: HTMLDivElement | null;
}

export interface SelectItemProps extends Omit<HTMLAttributes<HTMLDivElement>, "children" | "class" | "id" | "role"> {
	value: string;
	/** What the trigger shows; the text of the item by default. */
	label?: string;
	/** What typing matches; the label by default. */
	textValue?: string;
	disabled?: boolean;
	onHighlight?: () => void;
	onUnhighlight?: () => void;
	class?: ClassValue;
	children?: Snippet<[SelectItemState]>;
	child?: Snippet<[SelectChildState & SelectItemState]>;
	ref?: HTMLDivElement | null;
}
