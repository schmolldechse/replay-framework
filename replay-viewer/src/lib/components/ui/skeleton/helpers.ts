import type { SkeletonVariant } from "./types.ts";

const LENGTH = /^(auto|0|(\d+|\d*\.\d+)(px|rem|em|ch|lh|vw|vh|%))$/i;
// The functions of CSS that compute a length. Their arguments cannot leave the
// declaration: no semicolon, colon, quote or brace is allowed.
const FUNCTION = /^(calc|min|max|clamp)\([a-z0-9\s.,+\-*/%()]+\)$/i;

/**
 * A width or height for a style attribute: a number is read as pixels, a string
 * has to be a CSS length. Anything else is dropped, so a value cannot add
 * declarations of its own.
 */
export function dimension(value: string | number | undefined): string | undefined {
	if (typeof value === "number") return Number.isFinite(value) && value >= 0 ? `${value}px` : undefined;
	const text = value?.trim();
	return text && (LENGTH.test(text) || FUNCTION.test(text)) ? text : undefined;
}

/** The style attribute for the sizes a consumer asked for, if any is usable. */
export function sizeStyle(
	variant: SkeletonVariant,
	width: string | number | undefined,
	height: string | number | undefined
): string | undefined {
	let wide = dimension(width);
	let high = dimension(height);
	if (variant === "circle") wide = high = wide ?? high;
	return [wide && `width: ${wide}`, high && `height: ${high}`].filter(Boolean).join("; ") || undefined;
}
