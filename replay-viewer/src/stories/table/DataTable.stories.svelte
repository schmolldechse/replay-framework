<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { DataTable } from "#lib/components/ui/table/index.ts";

	interface Item {
		id: string;
		name: string;
		group: string;
		amount: number | null;
	}

	const { Story } = defineMeta({
		title: "Components/DataTable",
		component: DataTable,
		parameters: {
			docs: {
				description: {
					component:
						"A whole collection with search, filters, sorting, paging and selection. The edge under the rows shows the position among the pages."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";
	import { createDataTableState, type DataTableColumn } from "#lib/components/ui/table/index.ts";

	const GROUPS = ["First", "Second", "Third"];

	const items: Item[] = Array.from({ length: 137 }, (_, index) => ({
		id: `item-${index + 1}`,
		name: `Option ${index + 1}`,
		group: GROUPS[(index * 7) % 3]!,
		amount: index % 11 === 5 ? null : (index * 7919) % 48000
	}));

	const columns: DataTableColumn<Item>[] = [
		{ id: "name", label: "Name", getValue: (item) => item.name, sort: "text" },
		{
			id: "group",
			label: "Group",
			getValue: (item) => item.group,
			sort: "text",
			filter: { type: "select", options: GROUPS.map((group) => ({ value: group, label: group })) }
		},
		{ id: "amount", label: "Amount", align: "end", getValue: (item) => item.amount, sort: "number" }
	];

	const getRowId = (item: Item) => item.id;
	const selection = {
		getLabel: (item: Item) => item.name,
		canSelect: (item: Item) => item.amount !== null
	};

	let controlled = $state(createDataTableState({ page: 2, sorting: { columnId: "amount", direction: "descending" } }));
	let log = $state<string[]>([]);
	let failed = $state(true);
</script>

<Story name="Variants" asChild>
	<div class="grid gap-8">
		<p>With search, a filter, selection and actions</p>
		<DataTable data={items} {columns} {getRowId} {selection} label="Everything">
			{#snippet actions({ selectedIds })}
				<Button disabled={selectedIds.length === 0}>
					{selectedIds.length ? `Export ${selectedIds.length}` : "Export"}
				</Button>
			{/snippet}
		</DataTable>
		<p>Rows only: no search, no page sizes</p>
		<DataTable
			data={items.slice(0, 4)}
			columns={columns.map((column) => ({ ...column, filter: undefined }) as DataTableColumn<Item>)}
			{getRowId}
			searchable={false}
			pageSizeOptions={[]}
			label="Rows only"
		/>
		<p>With a playhead on the edge</p>
		<DataTable data={items} {columns} {getRowId} playhead label="With a playhead" />
	</div>
</Story>

<Story name="States" asChild>
	<div class="grid gap-8">
		<p>Loading</p>
		<DataTable data={[]} {columns} {getRowId} {selection} loading label="Loading" />
		<p>Empty</p>
		<DataTable data={[]} {columns} {getRowId} label="Empty" />
		<p>No results</p>
		<DataTable
			data={items}
			{columns}
			{getRowId}
			state={createDataTableState({ query: "nothing like this" })}
			label="No results"
		/>
		<p>Error</p>
		<DataTable data={items} {columns} {getRowId} error="The source ends in the middle of a record." label="Error" />
		<p>Own words, with a way out</p>
		<DataTable data={items} {columns} {getRowId} error={failed ? "The source did not answer." : null} label="Retry">
			{#snippet errorContent(message)}
				<p>{message}</p>
				<Button class="mt-3" onclick={() => (failed = false)}>Try again</Button>
			{/snippet}
		</DataTable>
		<DataTable data={[]} {columns} {getRowId} label="Own empty words">
			{#snippet emptyContent()}
				<p>Nothing has been recorded yet.</p>
			{/snippet}
		</DataTable>
	</div>
</Story>

<Story name="Controlled" asChild>
	<div class="grid gap-3">
		<div class="flex flex-wrap gap-3">
			<Button onclick={() => (controlled = { ...controlled, page: 1 })}>First page</Button>
			<Button onclick={() => (controlled = createDataTableState())}>Reset</Button>
		</div>
		<DataTable data={items} {columns} {getRowId} {selection} bind:state={controlled} label="Controlled" />
		<pre class="text-xs whitespace-pre-wrap">{JSON.stringify(controlled)}</pre>
	</div>
</Story>

<Story name="Callbacks" asChild>
	<div class="grid gap-3">
		<DataTable
			data={items}
			{columns}
			{getRowId}
			{selection}
			label="Callbacks"
			onStateChange={(next, reason) =>
				(log = [...log.slice(-4), `${reason}: page ${next.page}, ${next.selectedIds.length} selected`])}
		/>
		<ul class="text-sm" aria-live="polite">
			{#each log as line, index (index)}
				<li>{line}</li>
			{/each}
		</ul>
	</div>
</Story>

{#snippet open(item: Item)}
	<Button variant="text" size="small" aria-label="Open {item.name}">Open</Button>
{/snippet}

<Story name="Composition" asChild>
	<DataTable
		data={items}
		columns={[...columns, { id: "open", label: "Actions", align: "end", cell: open }] satisfies DataTableColumn<Item>[]}
		{getRowId}
		label="Own cells"
	/>
</Story>

<!-- `markedRowId` marks the row something outside the table points at. -->
<Story name="Marked row" asChild>
	<DataTable label="Options" data={items.slice(0, 5)} {columns} {getRowId} markedRowId="item-3" searchable={false} />
</Story>

<Story name="Keyboard" asChild>
	<div class="grid gap-3">
		<p>
			Tab moves through the tools, the column heads, the checkboxes and the pages. Space selects a row, Enter on a head sorts,
			and the region of the rows scrolls with the arrow keys.
		</p>
		<DataTable data={items} {columns} {getRowId} {selection} playhead label="Keyboard" />
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="max-w-xs">
		<DataTable
			data={[
				{
					id: "long",
					name: "A name that is much longer than the room there is for it on a narrow screen",
					group: "First",
					amount: 123456789012
				},
				...items
			]}
			{columns}
			{getRowId}
			{selection}
			label="A table with a long name that does not fit either"
		/>
	</div>
</Story>
