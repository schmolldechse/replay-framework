import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes } from "svelte/elements";

export type SkeletonVariant = "text" | "block" | "circle";

export interface SkeletonProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class" | "style" | "aria-hidden"> {
	variant?: SkeletonVariant;
	/** A number is read as pixels. A circle takes one of both for both sides. */
	width?: string | number;
	height?: string | number;
	class?: ClassValue;
	/** Renders your own element: spread `props` onto it. */
	child?: Snippet<[{ props: Record<string, unknown> }]>;
	ref?: HTMLSpanElement | null;
}
