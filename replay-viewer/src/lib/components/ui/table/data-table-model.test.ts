import { describe, expect, test } from "bun:test";
import { changeSelection, createDataTableState, deriveModel, nextSorting, pageSizes, prepareRows } from "./data-table-model.ts";
import type { DataTableColumn, DataTableState } from "./types.ts";

interface Row {
	id: string;
	name: string;
	kind: string;
	frames: number | undefined;
}

const data: Row[] = [
	{ id: "a", name: "packet 10", kind: "world", frames: 3 },
	{ id: "b", name: "packet 2", kind: "global", frames: undefined },
	{ id: "c", name: "sound", kind: "world", frames: 40 },
	{ id: "d", name: "block", kind: "state", frames: 1 }
];

const columns: DataTableColumn<Row>[] = [
	{ id: "name", label: "Name", getValue: (row) => row.name, sort: "text", filter: { type: "text" } },
	{
		id: "kind",
		label: "Kind",
		getValue: (row) => row.kind,
		searchable: false,
		filter: { type: "select", options: [{ value: "world", label: "World" }] }
	},
	{ id: "frames", label: "Frames", getValue: (row) => row.frames, sort: "number" }
];

const selection = { getLabel: (row: Row) => row.name, canSelect: (row: Row) => row.id !== "d" };
const rows = prepareRows(data, columns, (row) => row.id, selection);

const model = (state: Partial<DataTableState> = {}, searchable = true) =>
	deriveModel(rows, columns, createDataTableState(state), searchable);

const ids = (state: Partial<DataTableState> = {}, searchable = true) =>
	model(state, searchable)
		.visible.map((entry) => entry.id)
		.join("");

describe("search and filters", () => {
	test("searches the searchable columns", () => {
		expect(ids({ query: " PACKET " })).toBe("ab");
		expect(ids({ query: "world" })).toBe("");
		expect(ids({ query: "world" }, false)).toBe("abcd");
	});

	test("filters by text and by choice", () => {
		expect(ids({ columnFilters: { kind: "world" } })).toBe("ac");
		expect(ids({ columnFilters: { kind: "wor" } })).toBe("");
		expect(ids({ columnFilters: { name: "ound", kind: "world" } })).toBe("c");
		expect(ids({ columnFilters: { frames: "3" } })).toBe("abcd");
	});
});

describe("sorting", () => {
	test("reads numbers inside text", () => {
		expect(ids({ sorting: { columnId: "name", direction: "ascending" } })).toBe("dbac");
	});

	test("keeps missing values at the end both ways", () => {
		expect(ids({ sorting: { columnId: "frames", direction: "ascending" } })).toBe("dacb");
		expect(ids({ sorting: { columnId: "frames", direction: "descending" } })).toBe("cadb");
	});

	test("cycles", () => {
		expect(nextSorting(null, "name")).toEqual({ columnId: "name", direction: "ascending" });
		expect(nextSorting({ columnId: "name", direction: "ascending" }, "name")?.direction).toBe("descending");
		expect(nextSorting({ columnId: "name", direction: "descending" }, "name")).toBeNull();
		expect(nextSorting({ columnId: "name", direction: "descending" }, "kind")?.direction).toBe("ascending");
	});
});

describe("pages and selection", () => {
	test("shows a page that exists", () => {
		const last = model({ pageSize: 3, page: 9 });
		expect(last.state.page).toBe(2);
		expect([last.start, last.end, last.total]).toEqual([4, 4, 4]);
		const none = model({ query: "nothing" });
		expect([none.state.page, none.start, none.end]).toEqual([1, 0, 0]);
		expect(() => model({ pageSize: 0 })).toThrow("pageSize");
	});

	test("selects only rows that exist and may be selected", () => {
		const some = model({ selectedIds: ["a", "d", "gone"] });
		expect(some.state.selectedIds).toEqual(["a"]);
		expect(some.selectedRows.map((row) => row.id)).toEqual(["a"]);
		expect(some.somePageSelected).toBeTrue();
		expect(model({ selectedIds: ["a", "b", "c"] }).allPageSelected).toBeTrue();
		expect(model({ query: "block", selectedIds: ["a"] }).allPageSelected).toBeFalse();
	});

	test("changes the selection", () => {
		expect(changeSelection(["a"], ["b", "a"], true)).toEqual(["a", "b"]);
		expect(changeSelection(["a", "b"], ["a"], false)).toEqual(["b"]);
	});

	test("offers the page size in use", () => {
		expect(pageSizes([25, 10], 15)).toEqual([10, 15, 25]);
	});

	test("rejects a repeated id", () => {
		expect(() => prepareRows(data, columns, () => "same")).toThrow("same");
	});
});
