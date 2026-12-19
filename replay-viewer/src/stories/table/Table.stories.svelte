<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { TableRoot } from "#lib/components/ui/table/index.ts";

	const { Story } = defineMeta({
		title: "Components/Table",
		component: TableRoot,
		parameters: {
			docs: {
				description: {
					component:
						"Native table parts. Wrap a table in a `TableViewport` with a name, so that it scrolls sideways by itself. For search, sorting, paging and selection use `DataTable`."
				}
			}
		}
	});
</script>

<script lang="ts">
	import {
		TableBody,
		TableCaption,
		TableCell,
		TableFooter,
		TableHead,
		TableHeader,
		TableRow,
		TableViewport
	} from "#lib/components/ui/table/index.ts";

	const rows = [
		{ name: "Option one", note: "Supporting text", value: 12 },
		{ name: "Option two", note: "Supporting text", value: 340 },
		{ name: "Option three", note: "", value: 5600 }
	];
</script>

{#snippet head()}
	<TableHeader>
		<TableRow>
			<TableHead>Name</TableHead>
			<TableHead>Note</TableHead>
			<TableHead align="end">Value</TableHead>
		</TableRow>
	</TableHeader>
{/snippet}

{#snippet body(selected: number = -1)}
	<TableBody>
		{#each rows as row, index (row.name)}
			<TableRow selected={index === selected}>
				<TableCell>{row.name}</TableCell>
				<TableCell>{row.note || "-"}</TableCell>
				<TableCell align="end">{row.value}</TableCell>
			</TableRow>
		{/each}
	</TableBody>
{/snippet}

<Story name="Variants" asChild>
	<TableViewport aria-label="All parts">
		<TableRoot>
			<TableCaption>A caption, a head, rows and a foot</TableCaption>
			{@render head()}
			{@render body()}
			<TableFooter>
				<TableRow>
					<TableCell colspan={2}>Total</TableCell>
					<TableCell align="end">5952</TableCell>
				</TableRow>
			</TableFooter>
		</TableRoot>
	</TableViewport>
</Story>

<Story name="States" asChild>
	<div class="grid gap-3">
		<p>The second row is selected.</p>
		<TableViewport aria-label="Selected row">
			<TableRoot>
				{@render head()}
				{@render body(1)}
			</TableRoot>
		</TableViewport>
	</div>
</Story>

<Story name="Composition" asChild>
	<TableViewport aria-label="Own cells">
		<TableRoot>
			<TableHeader>
				<TableRow>
					<TableHead>Text</TableHead>
					<TableHead>Record</TableHead>
					<TableHead>Own element</TableHead>
				</TableRow>
			</TableHeader>
			<TableBody>
				<TableRow>
					<TableCell>Option one</TableCell>
					<TableCell valueKind="record">value-0001</TableCell>
					<TableCell>
						{#snippet child({ props })}
							<th {...props} scope="row">A row head</th>
						{/snippet}
					</TableCell>
				</TableRow>
			</TableBody>
		</TableRoot>
	</TableViewport>
</Story>

<Story name="Keyboard" asChild>
	<div class="grid gap-3">
		<p>Tab focuses the region; the arrow keys scroll it. The head stays while the rows scroll.</p>
		<TableViewport aria-label="Scrolling rows" class="max-h-48 max-w-sm">
			<TableRoot>
				{@render head()}
				<TableBody>
					{#each { length: 20 }, index}
						<TableRow>
							<TableCell>Option {index + 1}</TableCell>
							<TableCell>Supporting text that is long enough to need the whole width</TableCell>
							<TableCell align="end">{index * 37}</TableCell>
						</TableRow>
					{/each}
				</TableBody>
			</TableRoot>
		</TableViewport>
	</div>
</Story>
