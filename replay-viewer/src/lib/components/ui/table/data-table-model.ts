import type {
	DataTableColumn,
	DataTableSelection,
	DataTableSorting,
	DataTableState,
	DataTableValue,
	DataTableValueColumn
} from "./types.ts";

export interface DataTableEntry<T> {
	row: T;
	id: string;
	/** The values of the columns that have one, by column id. */
	values: Map<string, DataTableValue>;
	selectable: boolean;
	label: string;
}

export interface DataTableModel<T> {
	/** The state with a page that exists and only selected rows that exist. */
	state: DataTableState;
	/** Rows left after search and filters. */
	total: number;
	visible: DataTableEntry<T>[];
	/** The rows on the page, counted from 1. Both are 0 without rows. */
	start: number;
	end: number;
	selected: Set<string>;
	selectedRows: T[];
	selectablePageIds: string[];
	allPageSelected: boolean;
	somePageSelected: boolean;
}

export function createDataTableState(initial: Partial<DataTableState> = {}): DataTableState {
	return { sorting: null, query: "", columnFilters: {}, page: 1, pageSize: 10, selectedIds: [], ...initial };
}

const hasValue = <T>(column: DataTableColumn<T>): column is DataTableValueColumn<T> => column.getValue !== undefined;

export function prepareRows<T>(
	data: readonly T[],
	columns: readonly DataTableColumn<T>[],
	getRowId: (row: T) => string,
	selection?: DataTableSelection<T>
): DataTableEntry<T>[] {
	const seen = new Set<string>();
	const valueColumns = columns.filter(hasValue);

	return data.map((row) => {
		const id = getRowId(row);
		if (seen.has(id)) throw new Error(`DataTable: two rows have the id "${id}".`);
		seen.add(id);
		return {
			row,
			id,
			values: new Map(valueColumns.map((column) => [column.id, column.getValue(row)])),
			selectable: selection ? (selection.canSelect?.(row) ?? true) : false,
			label: selection?.getLabel(row) ?? id
		};
	});
}

export const isMissing = (value: DataTableValue): value is null | undefined | "" =>
	value === null || value === undefined || value === "" || (typeof value === "number" && Number.isNaN(value));

const text = (value: DataTableValue) => (isMissing(value) ? "" : String(value).toLocaleLowerCase());

function filterRows<T>(
	rows: DataTableEntry<T>[],
	columns: readonly DataTableColumn<T>[],
	state: DataTableState,
	searchable: boolean
): DataTableEntry<T>[] {
	const query = searchable ? state.query.trim().toLocaleLowerCase() : "";
	const searched = columns.filter((column) => hasValue(column) && column.searchable !== false).map((column) => column.id);
	const filters = columns.flatMap((column) => {
		const wanted = Object.hasOwn(state.columnFilters, column.id) ? state.columnFilters[column.id]!.trim() : "";
		return column.filter && wanted ? [{ id: column.id, type: column.filter.type, wanted }] : [];
	});

	if (!query && filters.length === 0) return rows;

	return rows.filter(
		(entry) =>
			(!query || searched.some((id) => text(entry.values.get(id)).includes(query))) &&
			filters.every(({ id, type, wanted }) =>
				type === "select"
					? String(entry.values.get(id) ?? "") === wanted
					: text(entry.values.get(id)).includes(wanted.toLocaleLowerCase())
			)
	);
}

const collator = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });

function sortRows<T>(
	rows: DataTableEntry<T>[],
	columns: readonly DataTableColumn<T>[],
	sorting: DataTableSorting | null
): DataTableEntry<T>[] {
	const column = columns.find((candidate) => candidate.id === sorting?.columnId);
	if (!sorting || !column?.sort) return rows;

	const factor = sorting.direction === "ascending" ? 1 : -1;
	const { id, sort } = column;

	return [...rows].sort((left, right) => {
		if (typeof sort === "function") return factor * sort(left.row, right.row);

		const a = left.values.get(id);
		const b = right.values.get(id);
		// Rows without a value stay at the end, whichever way the rest runs.
		if (isMissing(a) || isMissing(b)) return Number(isMissing(a)) - Number(isMissing(b));
		return factor * (sort === "number" ? Number(a) - Number(b) : collator.compare(String(a), String(b)));
	});
}

export function deriveModel<T>(
	rows: DataTableEntry<T>[],
	columns: readonly DataTableColumn<T>[],
	state: DataTableState,
	searchable: boolean
): DataTableModel<T> {
	if (!Number.isInteger(state.pageSize) || state.pageSize < 1) {
		throw new Error(`DataTable: \`pageSize\` must be a positive integer, not ${state.pageSize}.`);
	}

	const matching = sortRows(filterRows(rows, columns, state, searchable), columns, state.sorting);
	const pageCount = Math.max(Math.ceil(matching.length / state.pageSize), 1);
	const page = Math.min(Math.max(Math.trunc(state.page) || 1, 1), pageCount);
	const first = (page - 1) * state.pageSize;
	const visible = matching.slice(first, first + state.pageSize);

	const wanted = new Set(state.selectedIds);
	const selectedEntries = rows.filter((entry) => entry.selectable && wanted.has(entry.id));
	const selected = new Set(selectedEntries.map((entry) => entry.id));
	const selectablePageIds = visible.filter((entry) => entry.selectable).map((entry) => entry.id);
	const onPage = selectablePageIds.filter((id) => selected.has(id)).length;

	return {
		state: { ...state, page, selectedIds: [...selected] },
		total: matching.length,
		visible,
		start: visible.length === 0 ? 0 : first + 1,
		end: first + visible.length,
		selected,
		selectedRows: selectedEntries.map((entry) => entry.row),
		selectablePageIds,
		allPageSelected: onPage > 0 && onPage === selectablePageIds.length,
		somePageSelected: onPage > 0 && onPage < selectablePageIds.length
	};
}

/** Ascending, then descending, then the order of the data. */
export function nextSorting(current: DataTableSorting | null, columnId: string): DataTableSorting | null {
	if (current?.columnId !== columnId) return { columnId, direction: "ascending" };
	return current.direction === "ascending" ? { columnId, direction: "descending" } : null;
}

export function changeSelection(selected: readonly string[], ids: readonly string[], checked: boolean): string[] {
	const next = new Set(selected);
	for (const id of ids) {
		if (checked) next.add(id);
		else next.delete(id);
	}
	return [...next];
}

/** The choices of the page size, with the one in use among them. */
export function pageSizes(options: readonly number[], current: number): number[] {
	return [...new Set([...options, current])].sort((left, right) => left - right);
}
