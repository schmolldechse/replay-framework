import type { Snippet } from "svelte";
import type {
	ClassValue,
	HTMLAttributes,
	HTMLTableAttributes,
	HTMLTdAttributes,
	HTMLThAttributes,
	SvelteHTMLElements
} from "svelte/elements";

export type TableAlign = "start" | "end";
/** `record` sets the mono font for ids, packet names and other machine values. */
export type TableValueKind = "text" | "record";

type ChildProps = { props: Record<string, unknown> };

/** What every part offers besides its element's attributes. */
interface PartProps<Element extends HTMLElement> {
	class?: ClassValue | null;
	ref?: Element | null;
	children?: Snippet;
	/** Renders your own element: spread `props` onto it. */
	child?: Snippet<[ChildProps]>;
}

type Owned = "children" | "class";

type ViewportShared = Omit<HTMLAttributes<HTMLDivElement>, Owned | "aria-label" | "aria-labelledby" | "role" | "tabindex"> &
	PartProps<HTMLDivElement>;

/** A region that can be scrolled with the keyboard needs a name. */
export type TableViewportProps = ViewportShared &
	({ "aria-label": string; "aria-labelledby"?: string } | { "aria-label"?: string; "aria-labelledby": string });

export type TableRootProps = Omit<HTMLTableAttributes, Owned> & PartProps<HTMLTableElement>;
export type TableCaptionProps = Omit<SvelteHTMLElements["caption"], Owned> & PartProps<HTMLTableCaptionElement>;
export type TableSectionProps = Omit<HTMLAttributes<HTMLTableSectionElement>, Owned> & PartProps<HTMLTableSectionElement>;
export type TableRowProps = Omit<HTMLAttributes<HTMLTableRowElement>, Owned> &
	PartProps<HTMLTableRowElement> & {
		/** Marks the row. The control that selects it tells this to assistive technology. */
		selected?: boolean;
	};
export type TableHeadProps = Omit<HTMLThAttributes, Owned | "align"> & PartProps<HTMLTableCellElement> & { align?: TableAlign };
export type TableCellProps = Omit<HTMLTdAttributes, Owned | "align"> &
	PartProps<HTMLTableCellElement> & { align?: TableAlign; valueKind?: TableValueKind };

/** What a column is sorted, searched and filtered by. */
export type DataTableValue = string | number | null | undefined;
export type DataTableDirection = "ascending" | "descending";

export interface DataTableSorting {
	columnId: string;
	direction: DataTableDirection;
}

export interface DataTableState {
	sorting: DataTableSorting | null;
	query: string;
	columnFilters: Record<string, string>;
	/** Counted from 1. */
	page: number;
	pageSize: number;
	selectedIds: string[];
}

export type DataTableChangeReason =
	"sort" | "search" | "filter" | "page" | "page-size" | "selection" | "clear-filters" | "clear-selection";

export type DataTableFilter = { type: "text" } | { type: "select"; options: readonly { value: string; label: string }[] };

interface ColumnBase<T> {
	id: string;
	label: string;
	align?: TableAlign;
	valueKind?: TableValueKind;
	/** Draws the cell. Without it the value is written unchanged. */
	cell?: Snippet<[T]>;
}

export interface DataTableValueColumn<T> extends ColumnBase<T> {
	getValue: (row: T) => DataTableValue;
	sort?: "text" | "number" | ((left: T, right: T) => number);
	/** Part of the search unless `false`. */
	searchable?: boolean;
	filter?: DataTableFilter;
}

/** A column that only displays, for example a row's actions. */
export interface DataTableDisplayColumn<T> extends ColumnBase<T> {
	cell: Snippet<[T]>;
	getValue?: never;
	sort?: never;
	searchable?: never;
	filter?: never;
}

export type DataTableColumn<T> = DataTableValueColumn<T> | DataTableDisplayColumn<T>;

export interface DataTableSelection<T> {
	/** Names a row's checkbox. */
	getLabel: (row: T) => string;
	canSelect?: (row: T) => boolean;
}

export interface DataTableActionContext<T> {
	state: DataTableState;
	selectedIds: readonly string[];
	selectedRows: readonly T[];
}

export type DataTableEmptyReason = "empty" | "no-results";
export type DataTableStatus = "ready" | "loading" | "error" | DataTableEmptyReason;

export interface DataTableProps<T> extends Omit<HTMLAttributes<HTMLDivElement>, Owned> {
	/** The whole collection. The table sorts, filters and pages it. */
	data: readonly T[];
	columns: readonly DataTableColumn<T>[];
	getRowId: (row: T) => string;
	/** The name of the table. */
	label: string;
	state?: DataTableState;
	/** Called for changes made by the user, not when `state` is set from outside. */
	onStateChange?: (state: DataTableState, reason: DataTableChangeReason) => void;
	searchable?: boolean;
	pageSizeOptions?: readonly number[];
	/** The row something outside the table points at. */
	markedRowId?: string;
	/** Adds a column of checkboxes. */
	selection?: DataTableSelection<T>;
	actions?: Snippet<[DataTableActionContext<T>]>;
	loading?: boolean;
	error?: string | null;
	emptyContent?: Snippet<[DataTableEmptyReason]>;
	errorContent?: Snippet<[string]>;
	/** Lets the edge under the rows be dragged through the pages. */
	playhead?: boolean;
	tableAttributes?: Omit<HTMLTableAttributes, "aria-busy" | "children">;
	class?: ClassValue;
	ref?: HTMLDivElement | null;
}
