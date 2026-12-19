import type { ComponentProps, Snippet } from "svelte";
import type { ClassValue, HTMLAttributes, HTMLDialogAttributes } from "svelte/elements";
import type Button from "#lib/components/ui/Button.svelte";

export type DialogOpenReason = "trigger" | "close" | "escape" | "outside" | "native" | "programmatic";
export type DialogSize = "small" | "medium" | "large" | "viewport";
export type DialogHeadingLevel = 2 | 3 | 4 | 5 | 6;
export type DialogPosition = "viewport" | "trigger";
export type DialogSide = "top" | "right" | "bottom" | "left";
export type DialogAlign = "start" | "center" | "end";
export type DialogDismissBehavior = "close" | "ignore" | "defer-otherwise-close" | "defer-otherwise-ignore";

export interface DialogRootProps {
	open?: boolean;
	/** Whether the rest of the page is out of reach while the dialog is open. */
	modal?: boolean;
	onOpenChange?: (open: boolean, reason: DialogOpenReason) => void;
	onOpenChangeComplete?: (open: boolean) => void;
	children: Snippet;
}

/** A `Button` that opens and closes the dialog. */
export type DialogTriggerProps = ComponentProps<typeof Button>;

/** A `Button`; without content it is the cross in the corner. */
export type DialogCloseProps = ComponentProps<typeof Button>;

export interface DialogContentProps extends Omit<HTMLDialogAttributes, "children" | "open" | "closedby" | "aria-modal"> {
	size?: DialogSize;
	/** In the middle of the viewport, or next to the trigger. */
	position?: DialogPosition;
	side?: DialogSide;
	align?: DialogAlign;
	sideOffset?: number;
	collisionPadding?: number;
	closeOnEscape?: boolean;
	/** Defaults to `true` for a modal dialog and `false` otherwise. */
	closeOnOutsidePointer?: boolean;
	onEscapeKeydown?: (event: KeyboardEvent) => void;
	escapeKeydownBehavior?: DialogDismissBehavior;
	onInteractOutside?: (event: PointerEvent) => void;
	onFocusOutside?: (event: FocusEvent) => void;
	interactOutsideBehavior?: DialogDismissBehavior;
	initialFocus?: () => HTMLElement | null | undefined;
	returnFocus?: () => HTMLElement | null | undefined;
	restoreFocus?: boolean;
	onOpenAutoFocus?: (event: Event) => void;
	onCloseAutoFocus?: (event: Event) => void;
	/** Defaults to `true` for a modal dialog and `false` otherwise. */
	preventScroll?: boolean;
	/** How long after closing the page can be scrolled again, in milliseconds. */
	restoreScrollDelay?: number;
	preventOverflowTextSelection?: boolean;
	/** Keeps the content in the document while the dialog is closed. */
	forceMount?: boolean;
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[{ props: Record<string, unknown>; open: boolean }]>;
	ref?: HTMLDialogElement | null;
}

interface PartProps<Element extends HTMLElement> extends Omit<HTMLAttributes<Element>, "children"> {
	children?: Snippet;
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: Element | null;
}

export interface DialogTitleProps extends PartProps<HTMLHeadingElement> {
	level?: DialogHeadingLevel;
}

export type DialogDescriptionProps = PartProps<HTMLParagraphElement>;
export type DialogBodyProps = PartProps<HTMLDivElement>;
export type DialogActionsProps = PartProps<HTMLDivElement>;
