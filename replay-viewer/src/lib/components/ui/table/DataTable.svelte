<script lang="ts" generics="T">
	import ArrowDown from "@lucide/svelte/icons/arrow-down";
	import ArrowUp from "@lucide/svelte/icons/arrow-up";
	import ArrowUpDown from "@lucide/svelte/icons/arrow-up-down";
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import Button from "../Button.svelte";
	import Label from "../Label.svelte";
	import { CheckboxRoot } from "../checkbox/index.ts";
	import { InputControl, InputRoot } from "../input/index.ts";
	import {
		PaginationEllipsis,
		PaginationList,
		PaginationNext,
		PaginationPage,
		PaginationPrevious,
		PaginationRoot,
		PaginationStatus,
		PaginationTrack
	} from "../pagination/index.ts";
	import {
		SelectContent,
		SelectItem,
		SelectLabel,
		SelectRoot,
		SelectTrigger,
		SelectValue,
		SelectViewport
	} from "../select/index.ts";
	import { Skeleton } from "../skeleton/index.ts";
	import {
		changeSelection,
		createDataTableState,
		deriveModel,
		isMissing,
		nextSorting,
		pageSizes,
		prepareRows
	} from "./data-table-model.ts";
	import TableBody from "./TableBody.svelte";
	import TableCaption from "./TableCaption.svelte";
	import TableCell from "./TableCell.svelte";
	import TableHead from "./TableHead.svelte";
	import TableHeader from "./TableHeader.svelte";
	import TableRoot from "./TableRoot.svelte";
	import TableRow from "./TableRow.svelte";
	import TableViewport from "./TableViewport.svelte";
	import type { DataTableChangeReason, DataTableProps, DataTableState, DataTableStatus } from "./types.ts";

	/** A select reads "" as nothing chosen, so "All" needs a value of its own. */
	const ALL = "__all__";

	const id = $props.id();

	let {
		data,
		columns,
		getRowId,
		label,
		state: tableState = $bindable(createDataTableState()),
		onStateChange,
		searchable = true,
		pageSizeOptions = [10, 25, 50],
		markedRowId,
		selection,
		actions,
		loading = false,
		error = null,
		emptyContent,
		errorContent,
		playhead = false,
		tableAttributes,
		class: className,
		ref = $bindable(null),
		...restProps
	}: DataTableProps<T> = $props();

	const rows = $derived(prepareRows(data, columns, getRowId, selection));
	const model = $derived(deriveModel(rows, columns, tableState, searchable));
	const status = $derived<DataTableStatus>(
		error ? "error" : loading ? "loading" : data.length === 0 ? "empty" : model.total === 0 ? "no-results" : "ready"
	);
	const inactive = $derived(status === "loading" || status === "error");

	const hasSearch = $derived(searchable && columns.some((column) => column.getValue && column.searchable !== false));
	const filterColumns = $derived(columns.filter((column) => column.filter));
	const hasFilters = $derived(
		(hasSearch && tableState.query !== "") || Object.values(tableState.columnFilters).some((value) => value !== "")
	);
	const columnCount = $derived(columns.length + (selection ? 1 : 0));
	const selectedCount = $derived(model.selected.size);

	let toolbar: HTMLElement | undefined = $state();
	let selectAll: HTMLButtonElement | null = $state(null);

	/** One change by the user: the new state is set and reported once. */
	function commit(patch: Partial<DataTableState>, reason: DataTableChangeReason) {
		if (inactive) return;
		const next = { ...model.state, ...patch };
		if (JSON.stringify(next) === JSON.stringify(tableState)) return;
		tableState = next;
		onStateChange?.(next, reason);
	}

	/** Records may use keys that also exist on Object.prototype. */
	const filterValue = (columnId: string) =>
		Object.hasOwn(tableState.columnFilters, columnId) ? tableState.columnFilters[columnId]! : "";

	// Rows that disappear must not stay selected without being seen.
	function setQuery(value: unknown) {
		commit({ query: String(value ?? ""), page: 1, selectedIds: [] }, "search");
	}

	function setFilter(columnId: string, value: string) {
		const columnFilters = { ...tableState.columnFilters, [columnId]: value };
		if (!value) delete columnFilters[columnId];
		commit({ columnFilters, page: 1, selectedIds: [] }, "filter");
	}

	// Both buttons disable or remove themselves, which would drop the focus.
	function clearFilters() {
		commit({ query: "", columnFilters: {}, page: 1, selectedIds: [] }, "clear-filters");
		toolbar?.querySelector<HTMLElement>("input, [data-component='select-trigger']")?.focus();
	}

	function clearSelection() {
		commit({ selectedIds: [] }, "clear-selection");
		selectAll?.focus();
	}

	const select = (ids: readonly string[], checked: boolean) =>
		commit({ selectedIds: changeSelection(model.state.selectedIds, ids, checked) }, "selection");
</script>

<div
	{...restProps}
	bind:this={ref}
	class={className}
	data-component="data-table"
	data-state={status}
	aria-busy={status === "loading" ? true : undefined}
>
	{#if hasSearch || filterColumns.length || actions}
		<div data-data-table-toolbar bind:this={toolbar}>
			{#if hasSearch}
				<div data-data-table-search>
					<InputRoot disabled={inactive}>
						<Label for="{id}-search">Search</Label>
						<InputControl id="{id}-search" type="search" bind:value={() => tableState.query, setQuery} />
					</InputRoot>
				</div>
			{/if}

			{#each filterColumns as column (column.id)}
				<div data-data-table-filter>
					{#if column.filter?.type === "select"}
						{@const options = [{ value: ALL, label: "All" }, ...column.filter.options]}
						<SelectRoot
							type="single"
							items={options}
							disabled={inactive}
							bind:value={
								() => filterValue(column.id) || ALL,
								(value) => setFilter(column.id, value === undefined || value === ALL ? "" : value)
							}
						>
							<SelectLabel>{column.label}</SelectLabel>
							<SelectTrigger><SelectValue /></SelectTrigger>
							<SelectContent>
								<SelectViewport>
									{#each options as option (option.value)}
										<SelectItem value={option.value} label={option.label}>{option.label}</SelectItem>
									{/each}
								</SelectViewport>
							</SelectContent>
						</SelectRoot>
					{:else}
						<InputRoot disabled={inactive}>
							<Label for="{id}-filter-{column.id}">{column.label}</Label>
							<InputControl
								id="{id}-filter-{column.id}"
								bind:value={() => filterValue(column.id), (value) => setFilter(column.id, String(value ?? ""))}
							/>
						</InputRoot>
					{/if}
				</div>
			{/each}

			{#if hasSearch || filterColumns.length}
				<Button disabled={inactive || !hasFilters} onclick={clearFilters}>Clear filters</Button>
			{/if}

			{#if actions}
				<div data-data-table-actions>
					{@render actions({
						state: model.state,
						selectedIds: model.state.selectedIds,
						selectedRows: model.selectedRows
					})}
				</div>
			{/if}
		</div>
	{/if}

	{#if selection}
		<!-- Always there, so that selecting a first row moves nothing. -->
		<div data-data-table-selection>
			<span role="status">{selectedCount === 0 ? "None selected" : `${selectedCount} selected`}</span>
			{#if selectedCount > 0}
				<Button variant="text" disabled={inactive} onclick={clearSelection}>Clear selection</Button>
			{/if}
		</div>
	{/if}

	<TableViewport aria-label={label}>
		<TableRoot {...tableAttributes}>
			<TableCaption data-data-table-caption>{label}</TableCaption>
			<TableHeader>
				<TableRow>
					{#if selection}
						<TableHead data-data-table-check>
							<CheckboxRoot
								bind:ref={selectAll}
								aria-label="Select all rows on this page"
								disabled={inactive || model.selectablePageIds.length === 0}
								bind:checked={() => model.allPageSelected, (checked) => select(model.selectablePageIds, checked)}
								bind:indeterminate={() => model.somePageSelected, () => {}}
							/>
						</TableHead>
					{/if}
					{#each columns as column (column.id)}
						{@const direction = tableState.sorting?.columnId === column.id ? tableState.sorting.direction : undefined}
						<TableHead align={column.align} aria-sort={direction}>
							{#if column.sort}
								<button
									type="button"
									data-data-table-sort
									disabled={inactive}
									onclick={() => commit({ sorting: nextSorting(tableState.sorting, column.id), page: 1 }, "sort")}
								>
									{column.label}
									{#if direction === "ascending"}
										<ArrowUp aria-hidden="true" />
									{:else if direction === "descending"}
										<ArrowDown aria-hidden="true" />
									{:else}
										<ArrowUpDown aria-hidden="true" />
									{/if}
								</button>
							{:else}
								{column.label}
							{/if}
						</TableHead>
					{/each}
				</TableRow>
			</TableHeader>

			<TableBody>
				{#if status === "loading"}
					{#each { length: Math.min(tableState.pageSize, 10) }, line}
						<TableRow aria-hidden="true">
							{#if selection}<TableCell data-data-table-check></TableCell>{/if}
							{#each columns as column, index (column.id)}
								<TableCell align={column.align}>
									<Skeleton
										variant="text"
										width="{3 + ((line * 3 + index * 5) % 5)}rem"
										data-data-table-skeleton={column.align ?? "start"}
									/>
								</TableCell>
							{/each}
						</TableRow>
					{/each}
				{:else if status !== "ready"}
					<TableRow>
						<TableCell colspan={columnCount} data-data-table-message>
							<div data-data-table-message-body>
								{#if status === "error"}
									<div role="alert">
										<p data-data-table-error><CircleAlert aria-hidden="true" /> Unable to display data</p>
										{#if errorContent}{@render errorContent(error!)}{:else}<p>{error}</p>{/if}
									</div>
								{:else if emptyContent}
									{@render emptyContent(status)}
								{:else}
									<p>{status === "empty" ? "No data" : "No results"}</p>
								{/if}
							</div>
						</TableCell>
					</TableRow>
				{:else}
					{#each model.visible as entry (entry.id)}
						<TableRow
							selected={model.selected.has(entry.id) || entry.id === markedRowId}
							aria-current={entry.id === markedRowId ? "true" : undefined}
							data-row-id={entry.id}
						>
							{#if selection}
								<TableCell data-data-table-check>
									<CheckboxRoot
										aria-label="Select {entry.label}"
										title={entry.selectable ? undefined : "Not selectable"}
										disabled={!entry.selectable}
										bind:checked={() => model.selected.has(entry.id), (checked) => select([entry.id], checked)}
									/>
								</TableCell>
							{/if}
							{#each columns as column (column.id)}
								<TableCell align={column.align} valueKind={column.valueKind}>
									{#if column.cell}
										{@render column.cell(entry.row)}
									{:else if isMissing(entry.values.get(column.id))}
										<span data-data-table-missing aria-hidden="true">-</span>
										<span data-data-table-spoken>Not available</span>
									{:else}
										{entry.values.get(column.id)}
									{/if}
								</TableCell>
							{/each}
						</TableRow>
					{/each}
				{/if}
			</TableBody>
		</TableRoot>
	</TableViewport>

	<PaginationRoot
		count={model.total}
		perPage={tableState.pageSize}
		alwaysShow
		data-data-table-pages
		disabled={inactive}
		label="{label} pages"
		bind:page={() => model.state.page, (page) => commit({ page }, "page")}
	>
		{#snippet children({ pages, pageCount })}
			<!-- One page has nothing to turn: no track and no page buttons. -->
			{#if pageCount > 1}
				<PaginationTrack variant="edge" {playhead} />
			{/if}
			<div data-data-table-footer>
				<span data-data-table-range role="status">
					{#if status === "loading"}
						Loading data
					{:else if status === "error"}
						Data unavailable
					{:else if model.total === 0}
						0 rows
					{:else if pageCount > 1}
						{model.start}–{model.end} of {model.total}
					{:else}
						{model.total} {model.total === 1 ? "row" : "rows"}
					{/if}
				</span>

				<!-- A page size matters once there are more rows than the smallest one. -->
				{#if pageSizeOptions.length && model.total > Math.min(...pageSizeOptions)}
					{@const sizes = pageSizes(pageSizeOptions, tableState.pageSize).map((size) => ({
						value: String(size),
						label: String(size)
					}))}
					<div data-data-table-size>
						<span aria-hidden="true">Rows</span>
						<SelectRoot
							type="single"
							items={sizes}
							disabled={inactive}
							bind:value={
								() => String(tableState.pageSize), (value) => value && commit({ pageSize: Number(value), page: 1 }, "page-size")
							}
						>
							<SelectTrigger aria-label="Rows per page"><SelectValue /></SelectTrigger>
							<SelectContent>
								<SelectViewport>
									{#each sizes as size (size.value)}
										<SelectItem value={size.value} label={size.label}>{size.label}</SelectItem>
									{/each}
								</SelectViewport>
							</SelectContent>
						</SelectRoot>
					</div>
				{/if}

				{#if pageCount > 1}
					<PaginationList>
						<PaginationPrevious />
						{#each pages as item (item.key)}
							{#if item.type === "page"}
								<PaginationPage page={item} />
							{:else}
								<PaginationEllipsis />
							{/if}
						{/each}
						<PaginationStatus />
						<PaginationNext />
					</PaginationList>
				{/if}
			</div>
		{/snippet}
	</PaginationRoot>
</div>

<style>
	/* One closed panel: tools at the head, data in the middle, paging at the foot. */
	:global([data-component="data-table"]) {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		color: var(--ink);
		font: 0.875rem/1.4 var(--font-sans);
	}

	[data-data-table-toolbar] {
		display: flex;
		flex-wrap: wrap;
		align-items: end;
		gap: 10px;
		padding: 10px 12px;
	}

	[data-data-table-search] {
		min-width: 0;
		flex: 999 1 14rem;
	}

	[data-data-table-filter] {
		min-width: 0;
		flex: 1 1 11rem;
		/* Without a search a filter would take the whole line. */
		max-width: 20rem;
	}

	[data-data-table-actions] {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		margin-inline-start: auto;
	}

	[data-data-table-selection] {
		display: flex;
		min-height: 44px;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 8px;
		border-top: 1px solid var(--line);
		padding: 2px 12px;
		color: var(--ink-secondary);
		font-size: 0.8125rem;
	}

	[data-data-table-toolbar] + :global([data-component="table-viewport"]),
	[data-data-table-selection] + :global([data-component="table-viewport"]) {
		border-top: 1px solid var(--line-strong);
	}

	/* The message below is as wide as the region, also when the table is wider. */
	:global([data-component="data-table"] > [data-component="table-viewport"]) {
		container-type: inline-size;
		background: var(--surface-page);
	}

	:global([data-component="data-table"] > [data-component="table-viewport"]:first-child) {
		border-radius: var(--radius-panel) var(--radius-panel) 0 0;
	}

	/* Named for assistive technology; the page around it shows its own title. */
	:global([data-data-table-caption]),
	[data-data-table-spoken] {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	:global([data-data-table-caption]) {
		padding: 0;
	}

	:global([data-data-table-check]) {
		width: 1%;
		padding-inline-end: 0;
	}

	[data-data-table-sort] {
		display: inline-flex;
		height: 28px;
		align-items: center;
		gap: 6px;
		border: 0;
		border-radius: var(--radius-control);
		background: transparent;
		padding: 0;
		color: inherit;
		font: inherit;
		cursor: pointer;
	}

	[data-data-table-sort]:hover:not(:disabled) {
		color: var(--ink);
	}

	[data-data-table-sort]:disabled {
		cursor: not-allowed;
	}

	/* As high as the capitals and raised onto their middle: a box centered on the
	   line would hang below the words. */
	[data-data-table-sort] :global(svg) {
		width: 12px;
		height: 12px;
		flex: none;
		translate: 0 -1px;
		opacity: 0.5;
	}

	/* Beside a number the arrow stands before the words, so they line up. */
	:global([data-component="table-head"][data-align="end"]) [data-data-table-sort] {
		flex-direction: row-reverse;
	}

	:global([data-component="table-head"][aria-sort]) [data-data-table-sort] {
		color: var(--ink);
	}

	:global([data-component="table-head"][aria-sort]) [data-data-table-sort] :global(svg) {
		color: var(--accent);
		opacity: 1;
	}

	[data-data-table-missing] {
		color: var(--ink-muted);
	}

	:global([data-data-table-skeleton="end"]) {
		margin-inline-start: auto;
	}

	:global([data-data-table-message]) {
		padding: 0;
		white-space: normal;
	}

	[data-data-table-message-body] {
		position: sticky;
		left: 0;
		display: grid;
		width: 100cqi;
		min-height: 12rem;
		place-content: center;
		justify-items: center;
		padding: 16px;
		color: var(--ink-secondary);
		text-align: center;
	}

	[data-data-table-message-body] :global(p) {
		margin: 0;
		overflow-wrap: anywhere;
	}

	[data-data-table-error] {
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 6px;
		margin-bottom: 4px;
		color: var(--failure-text);
		font-weight: 600;
	}

	[data-data-table-error] :global(svg) {
		width: 16px;
		height: 16px;
		flex: none;
	}

	/* The footer spans the table, with the track above it or without. */
	:global([data-component="pagination"][data-data-table-pages]) {
		grid-template-columns: minmax(0, 1fr);
	}

	[data-data-table-footer] {
		container-type: inline-size;
		display: flex;
		width: 100%;
		min-width: 0;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 8px 16px;
		padding: 0 12px 8px;
	}

	/* Without the track the footer draws the line itself. */
	[data-data-table-footer]:first-child {
		min-height: 36px;
		border-top: 1px solid var(--line-strong);
		padding-block: 6px;
	}

	[data-data-table-range] {
		color: var(--ink-muted);
		font-size: 0.8125rem;
		font-variant-numeric: tabular-nums;
	}

	[data-data-table-size] {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-inline-end: auto;
		color: var(--ink-muted);
		font-size: 0.8125rem;
	}

	[data-data-table-size] > :global([data-component="select"]) {
		width: 5.5rem;
	}

	/* Narrow: the count and the page size share a line, the pages get their own. */
	@container (max-width: 34rem) {
		[data-data-table-size] {
			margin-inline: auto 0;
		}

		[data-data-table-footer] > :global([data-component="pagination-list"]) {
			flex-basis: 100%;
		}
	}
</style>
