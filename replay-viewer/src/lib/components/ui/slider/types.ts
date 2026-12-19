import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes } from "svelte/elements";

export type SliderType = "single" | "multiple";
export type SliderOrientation = "horizontal" | "vertical";
export type SliderDirection = "ltr" | "rtl";
/** `contain` keeps the thumbs inside the track, `exact` centers them on their value. */
export type SliderThumbPositioning = "exact" | "contain";
export type SliderLabelPosition = "top" | "bottom" | "left" | "right";

export interface SliderTickItem {
	value: number;
	index: number;
}

export interface SliderRootState {
	tickItems: SliderTickItem[];
	/** The values of the thumbs. */
	thumbs: number[];
}

/** What a `child` snippet receives: spread `props` onto the element it renders. */
export interface SliderChildState {
	props: Record<string, unknown>;
}

interface PartProps {
	class?: ClassValue;
	children?: Snippet;
	child?: Snippet<[SliderChildState]>;
	ref?: HTMLSpanElement | null;
}

type ValueProps =
	| {
			type: "single";
			value?: number;
			onValueChange?: (value: number) => void;
			/** Called when a drag or a key is released. */
			onValueCommit?: (value: number) => void;
			autoSort?: never;
	  }
	| {
			type: "multiple";
			value?: number[];
			onValueChange?: (value: number[]) => void;
			onValueCommit?: (value: number[]) => void;
			/** Keeps the values in order when thumbs pass each other. */
			autoSort?: boolean;
	  };

interface RootSharedProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class" | "dir"> {
	min?: number;
	max?: number;
	/** A width of a step, or the values the thumbs snap to. */
	step?: number | number[];
	orientation?: SliderOrientation;
	dir?: SliderDirection;
	disabled?: boolean;
	thumbPositioning?: SliderThumbPositioning;
	/** Percent of the track left free at both ends, in place of `thumbPositioning`. */
	trackPadding?: number;
	class?: ClassValue;
	children?: Snippet<[SliderRootState]>;
	child?: Snippet<[SliderChildState & SliderRootState]>;
	ref?: HTMLSpanElement | null;
}

export type SliderRootProps = RootSharedProps & ValueProps;

export interface SliderRangeProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class">, PartProps {}

export interface SliderThumbProps
	extends
		Omit<
			HTMLAttributes<HTMLSpanElement>,
			"children" | "class" | "role" | "tabindex" | "aria-valuemin" | "aria-valuemax" | "aria-valuenow" | "aria-orientation"
		>,
		PartProps {
	index: number;
	disabled?: boolean;
}

export interface SliderThumbLabelProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class">, PartProps {
	index: number;
	position?: SliderLabelPosition;
}

export interface SliderTickProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class">, PartProps {
	index: number;
}

export interface SliderTickLabelProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class">, PartProps {
	index: number;
	position?: SliderLabelPosition;
}
