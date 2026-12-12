import type { Snippet } from "svelte";
import type { ClassValue, HTMLAttributes } from "svelte/elements";

/** One item of the window, placed along the scrolling axis. */
export interface VirtualItem {
	index: number;
	key: string | number;
	/** Where the item starts, from the start of the list. */
	start: number;
	size: number;
	end: number;
}

/** What `onChange` hears about the window. */
export interface VirtualListState {
	/** The first and the last index that are rendered, `-1` for an empty list. */
	first: number;
	last: number;
	/** The scroll position and the size of the visible part. */
	offset: number;
	viewport: number;
	scrolling: boolean;
	total: number;
}

export interface RangeExtractorArgs {
	/** The indexes in view, and the indexes the overscan adds to them. */
	first: number;
	last: number;
	overscan: number;
	count: number;
}

export interface ScrollOptions {
	/** `auto` scrolls only as far as needed. Default `auto`. */
	align?: "start" | "center" | "end" | "auto";
	behavior?: ScrollBehavior;
}

export interface VirtualListProps extends Omit<
	HTMLAttributes<HTMLDivElement>,
	"children" | "class" | "role" | "tabindex" | "aria-label"
> {
	/** The name of the scrolling region. */
	label: string;
	/** How many items there are, also those not rendered. */
	count: number;
	/** The size of an item before it is measured, in pixels. A number is the size of every item. */
	estimateSize: number | ((index: number) => number);
	/** Items rendered beyond the visible part on each side. Default 4. */
	overscan?: number;
	/** Pixels between two items. */
	gap?: number;
	paddingStart?: number;
	paddingEnd?: number;
	/** Scrolls and places along the horizontal axis. */
	horizontal?: boolean;
	/** A stable key of an item, so that its measured size follows it when the list changes. Default the index. */
	getItemKey?: (index: number) => string | number;
	/** Measures the rendered items, so that an item can be taller than estimated. Default true. */
	measure?: boolean;
	/** The scroll position the list starts at. */
	initialOffset?: number;
	/** Chooses the indexes to render; the default is the visible ones and the overscan. */
	rangeExtractor?: (args: RangeExtractorArgs) => number[];
	/** Called when the window, the scroll position or the size changes. */
	onChange?: (state: VirtualListState) => void;
	/** Called once for each `count`, when the last items come within `endThreshold` of the visible part. */
	onEndReached?: () => void;
	/** Items before the end that count as reaching it. Default 6. */
	endThreshold?: number;
	/** The role of the scrolling element. Default `region`. */
	role?: "region" | "table" | "grid" | "listbox" | "list";
	/** The role of the element that holds the items. Default `list`. */
	listRole?: "list" | "rowgroup" | "listbox" | "group";
	/** The role of each item; `none` leaves the role to what the item renders. Default `listitem`. */
	itemRole?: "listitem" | "row" | "option" | "none";
	/** What the item looks like. */
	item: Snippet<[VirtualItem]>;
	/** Stays at the start of the scrolling area, in view. */
	header?: Snippet;
	/** Follows the last item, and is in view once the end is. */
	footer?: Snippet;
	class?: ClassValue;
	ref?: HTMLDivElement | null;
}
