import type { ComponentProps, Snippet } from "svelte";
import type { HTMLAttributes } from "svelte/elements";
import type Button from "#lib/components/ui/Button.svelte";

export type ToastVariant = "neutral" | "info" | "success" | "warning" | "error" | "loading";
export type ToastPriority = "normal" | "high";
export type ToastPosition = "top-start" | "top-end" | "bottom-start" | "bottom-end";
export type ToastSwipeDirection = "up" | "down" | "left" | "right";
export type ToastSide = "top" | "right" | "bottom" | "left";
export type ToastAlign = "start" | "center" | "end";

export interface ToastAction {
	label: string;
	/** While a returned promise is pending, the button is busy. */
	onAction: () => unknown;
	/** True unless set to false. */
	dismissOnAction?: boolean;
}

/** A toast next to an element instead of in the stack. */
export interface ToastAnchor {
	anchor: Element | (() => Element | null | undefined);
	side?: ToastSide;
	align?: ToastAlign;
	sideOffset?: number;
	collisionPadding?: number;
}

export interface ToastOptions<Data = unknown> {
	/** Adding an existing id updates that toast. */
	id?: string;
	title: string;
	description?: string;
	variant?: ToastVariant;
	/** `high` is announced at once. */
	priority?: ToastPriority;
	/** Milliseconds, at least 5000. With `null` the toast stays until it is dismissed. */
	duration?: number | null;
	action?: ToastAction;
	dismissible?: boolean;
	/** For custom rendering. */
	data?: Data;
	positioner?: ToastAnchor;
	onClose?: () => void;
	onRemove?: () => void;
}

export type ToastUpdate<Data = unknown> = Partial<Omit<ToastOptions<Data>, "id">>;

export type ToastRecord<Data = unknown> = Readonly<
	ToastOptions<Data> & {
		id: string;
		variant: ToastVariant;
		priority: ToastPriority;
		dismissible: boolean;
		/** Increases with every change and restarts the time. */
		revision: number;
		/** Dismissed and on its way out. */
		ending: boolean;
	}
>;

/** A title, or all the options of the toast. */
export type ToastMessage<Value> = string | ToastUpdate | ((value: Value) => string | ToastUpdate);

export interface ToastPromiseOptions<Value> {
	loading: string | ToastOptions;
	success: ToastMessage<Value>;
	error: ToastMessage<unknown>;
}

export interface ToastController {
	/** In the order they were added. */
	readonly toasts: readonly ToastRecord[];
	add(options: ToastOptions): string;
	update(id: string, update: ToastUpdate): boolean;
	dismiss(id: string): boolean;
	dismissAll(): void;
	/** Takes a toast away without waiting for it to leave. */
	remove(id: string): boolean;
	/** One toast that goes from loading to success or error. Returns `promise`. */
	promise<Value>(promise: Promise<Value>, options: ToastPromiseOptions<Value>): Promise<Value>;
}

export interface ToastProviderProps {
	controller?: ToastController;
	/** How many toasts of the stack are shown. */
	limit?: number;
	/** For toasts without a `duration`. Errors and loading toasts stay. */
	defaultDuration?: number | null;
	pauseWhenPageHidden?: boolean;
	label?: string;
	children?: Snippet;
}

export interface ToastViewportProps extends Omit<HTMLAttributes<HTMLElement>, "children" | "popover" | "aria-label"> {
	position?: ToastPosition;
	/** Moves the focus to the newest toast and back. */
	hotkey?: string;
	/** Renders one toast. Without it the default toast is used. */
	children?: Snippet<[ToastRecord]>;
	ref?: HTMLElement | null;
}

interface PartProps extends Omit<HTMLAttributes<HTMLDivElement>, "children"> {
	children?: Snippet;
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: HTMLDivElement | null;
}

export interface ToastRootProps extends PartProps {
	toast: ToastRecord;
	/** By default toward the nearest edges of the viewport. */
	swipeDirection?: ToastSwipeDirection | ToastSwipeDirection[];
}

export interface ToastContentProps extends PartProps {
	/** The icon of the variant in front of the content. */
	icon?: boolean;
}

export type ToastTitleProps = PartProps;
export type ToastDescriptionProps = PartProps;
export type ToastActionProps = ComponentProps<typeof Button>;
export type ToastCloseProps = ComponentProps<typeof Button>;

export interface ToastPositionerProps extends PartProps {
	toast: ToastRecord;
	/** The four below override the toast's own `positioner`. */
	anchor?: ToastAnchor["anchor"];
	side?: ToastSide;
	align?: ToastAlign;
	sideOffset?: number;
	collisionPadding?: number;
}

export interface ToastArrowProps extends PartProps {
	width?: number;
	height?: number;
}
