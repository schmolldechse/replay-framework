import type { Snippet } from "svelte";
import type { ClassValue, HTMLAnchorAttributes, HTMLAttributes, HTMLButtonAttributes, HTMLLiAttributes } from "svelte/elements";

export type PaginationOrientation = "horizontal" | "vertical";
export type PaginationTrackVariant = "line" | "edge";
export type PaginationTriggerState = "current" | "available" | "disabled";

export type PaginationItem = { type: "page"; value: number; key: string } | { type: "ellipsis"; key: string };
export type PaginationPageItem = Extract<PaginationItem, { type: "page" }>;

/** The items on the current page, counted from 1. Both are 0 without items. */
export interface PaginationRange {
	start: number;
	end: number;
}

export interface PaginationState {
	pages: PaginationItem[];
	range: PaginationRange;
	pageCount: number;
	currentPage: number;
}

/** What every part offers besides its element's attributes. */
interface PartProps<Element extends HTMLElement> {
	class?: ClassValue;
	ref?: Element | null;
}

type ChildProps = { props: Record<string, unknown> };

export interface PaginationRootProps
	extends Omit<HTMLAttributes<HTMLElement>, "aria-label" | "children" | "class">, PartProps<HTMLElement> {
	/** How many items there are. */
	count: number;
	perPage?: number;
	/** Counted from 1. A page outside the range is shown as the nearest one. */
	page?: number;
	/** Called for changes made by the user, not when `page` is set from outside. */
	onPageChange?: (page: number) => void;
	/** Pages shown on each side of the current one. */
	siblingCount?: number;
	/** Pages shown at each end. */
	boundaryCount?: number;
	/** The arrow keys continue at the other end. */
	loop?: boolean;
	orientation?: PaginationOrientation;
	/** Renders links. The address then decides the page: pass it back as `page`. */
	getHref?: (page: number) => string;
	disabled?: boolean;
	/** Also rendered when there is only one page. */
	alwaysShow?: boolean;
	/** The name of the navigation. */
	label?: string;
	children?: Snippet<[PaginationState]>;
	/** Renders your own element: spread `props` onto it. */
	child?: Snippet<[PaginationState & ChildProps]>;
}

export interface PaginationListProps
	extends Omit<HTMLAttributes<HTMLUListElement>, "children" | "class">, PartProps<HTMLUListElement> {
	children?: Snippet;
	child?: Snippet<[ChildProps]>;
}

type TriggerOwned = "aria-current" | "aria-disabled" | "children" | "class" | "disabled" | "href" | "type";
type TriggerAttributes = Omit<HTMLButtonAttributes, TriggerOwned> & Omit<HTMLAnchorAttributes, TriggerOwned | "type">;

export interface PaginationStepProps
	extends Omit<TriggerAttributes, "onclick">, PartProps<HTMLButtonElement | HTMLAnchorElement> {
	onclick?: (event: MouseEvent) => void;
	/** Replaces the arrow. */
	label?: Snippet;
	child?: Snippet<[ChildProps & { disabled: boolean }]>;
}

export interface PaginationPageProps
	extends Omit<TriggerAttributes, "onclick">, PartProps<HTMLButtonElement | HTMLAnchorElement> {
	onclick?: (event: MouseEvent) => void;
	/** An item of `pages`. */
	page: PaginationPageItem;
	children?: Snippet<[{ selected: boolean }]>;
	child?: Snippet<[ChildProps & { selected: boolean }]>;
}

export interface PaginationEllipsisProps extends Omit<HTMLLiAttributes, "children" | "class">, PartProps<HTMLLIElement> {
	/** Read instead of the three dots. */
	label?: string;
	children?: Snippet;
	child?: Snippet<[ChildProps]>;
}

export interface PaginationStatusProps extends Omit<HTMLLiAttributes, "children" | "class">, PartProps<HTMLLIElement> {
	children?: Snippet<[{ currentPage: number; pageCount: number }]>;
	child?: Snippet<[ChildProps & { currentPage: number; pageCount: number }]>;
}

export interface PaginationTrackProps
	extends
		Omit<
			HTMLAttributes<HTMLDivElement>,
			| "aria-label"
			| "aria-orientation"
			| "aria-valuemax"
			| "aria-valuemin"
			| "aria-valuenow"
			| "aria-valuetext"
			| "children"
			| "class"
			| "role"
			| "tabindex"
		>,
		PartProps<HTMLDivElement> {
	/** `line` stands under the pages, `edge` is the lower edge of a table. */
	variant?: PaginationTrackVariant;
	/**
	 * Lets the user drag, click and key through the pages. Without it the track
	 * only shows the position. On by default for `line`, off for `edge`.
	 */
	playhead?: boolean;
	/** The name of the playhead. */
	label?: string;
	/** What is read for a page. */
	getValueText?: (page: number, pageCount: number) => string;
	child?: Snippet<[ChildProps & { page: number; pageCount: number }]>;
}
