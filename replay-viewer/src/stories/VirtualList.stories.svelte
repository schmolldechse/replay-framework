<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import VirtualList from "#lib/components/ui/virtual-list/VirtualList.svelte";

	const { Story } = defineMeta({
		title: "Components/VirtualList",
		component: VirtualList,
		parameters: {
			docs: {
				description: {
					component:
						"A scrolling list that renders only the items in view, with a few more on each side. Items may differ in height, and the list can ask for more when its end comes near."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";
	import type { VirtualListState } from "#lib/components/ui/virtual-list/index.ts";

	const label = (index: number) => `Item ${index + 1}`;
	const long = (index: number) =>
		index % 7 === 3
			? "A very long label that has to wrap onto a second line and then a third line when the list is narrow"
			: label(index);

	let loaded = $state(30);
	let reached = $state(0);
	let report = $state<VirtualListState>();
	let list = $state<ReturnType<typeof VirtualList>>();

	function more() {
		reached++;
		setTimeout(() => (loaded += 30), 400);
	}
</script>

<Story name="Fixed height" asChild>
	<VirtualList label="Fixed items" count={10000} estimateSize={32} measure={false} class="frame">
		{#snippet item({ index })}
			<div class="row">{label(index)}</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Measured height" asChild>
	<VirtualList label="Items of different height" count={500} estimateSize={32} class="frame">
		{#snippet item({ index })}
			<div class="row">{long(index)}</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Spacing" asChild>
	<VirtualList
		label="Items with a gap"
		count={200}
		estimateSize={40}
		gap={8}
		paddingStart={12}
		paddingEnd={12}
		overscan={8}
		class="frame"
	>
		{#snippet item({ index })}
			<div class="card">{label(index)}</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Horizontal" asChild>
	<VirtualList label="Items side by side" count={500} estimateSize={120} horizontal measure={false} class="strip">
		{#snippet item({ index })}
			<div class="tile">{index + 1}</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Keys" asChild>
	<VirtualList
		label="Items with keys"
		count={50}
		estimateSize={32}
		getItemKey={(index) => `row-${index * 2}`}
		initialOffset={320}
		class="frame"
	>
		{#snippet item({ index, key })}
			<div class="row">{key}</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Header and footer" asChild>
	<VirtualList label="Items with a header and a footer" count={80} estimateSize={32} class="frame">
		{#snippet header()}
			<div class="head">Sticky header</div>
		{/snippet}
		{#snippet item({ index })}
			<div class="row">{label(index)}</div>
		{/snippet}
		{#snippet footer()}
			<div class="foot">{80} items, end of the list.</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Roles" asChild>
	<VirtualList
		label="Rows of a table"
		role="table"
		listRole="rowgroup"
		itemRole="row"
		count={100}
		estimateSize={32}
		aria-rowcount={100}
		class="frame"
	>
		{#snippet item({ index })}
			<div class="row">
				<span role="cell">{label(index)}</span>
			</div>
		{/snippet}
	</VirtualList>
	<VirtualList label="Options" role="listbox" listRole="listbox" itemRole="option" count={30} estimateSize={32} class="frame">
		{#snippet item({ index })}
			<div class="row">{label(index)}</div>
		{/snippet}
	</VirtualList>
	<VirtualList label="Items that render their own role" itemRole="none" count={30} estimateSize={32} class="frame">
		{#snippet item({ index })}
			<div role="listitem" class="row">{label(index)}</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Loading on" asChild>
	<VirtualList label="Items that load on" count={loaded} estimateSize={32} onEndReached={more} endThreshold={4} class="frame">
		{#snippet item({ index })}
			<div class="row">{label(index)}</div>
		{/snippet}
		{#snippet footer()}
			<div class="foot">{loaded} items</div>
		{/snippet}
	</VirtualList>
	<p>The end was reached {reached} times.</p>
</Story>

<Story name="Callbacks" asChild>
	<VirtualList
		bind:this={list}
		label="Items that report"
		count={1000}
		estimateSize={32}
		rangeExtractor={({ first, last, overscan, count }) => {
			// The first item stays rendered.
			const from = Math.max(0, first - overscan);
			const to = Math.min(count - 1, last + overscan);
			return [0, ...Array.from({ length: to - from + 1 }, (_, step) => from + step).filter((index) => index > 0)];
		}}
		onChange={(state) => (report = state)}
		class="frame"
	>
		{#snippet item({ index })}
			<div class="row">{label(index)}</div>
		{/snippet}
	</VirtualList>
	<div class="actions">
		<Button size="small" onclick={() => list?.scrollToIndex(500, { align: "center" })}>To item 501</Button>
		<Button size="small" onclick={() => list?.scrollToOffset(0, { behavior: "smooth" })}>To the start</Button>
		<Button size="small" onclick={() => list?.measure()}>Measure again</Button>
	</div>
	<p>
		Rendered {report?.first}–{report?.last} of 1000, at {Math.round(report?.offset ?? 0)}px{report?.scrolling
			? ", scrolling"
			: ""}.
	</p>
</Story>

<Story name="States" asChild>
	<VirtualList label="An empty list" count={0} estimateSize={32} class="frame">
		{#snippet item({ index })}
			<div class="row">{label(index)}</div>
		{/snippet}
		{#snippet footer()}
			<p class="foot">Nothing to show.</p>
		{/snippet}
	</VirtualList>
	<VirtualList label="A list that is not scrolled" count={3} estimateSize={32} class="frame">
		{#snippet item({ index })}
			<div class="row">{label(index)}</div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Keyboard" asChild>
	<ul>
		<li><kbd>Tab</kbd> focuses the list.</li>
		<li><kbd>↑</kbd> <kbd>↓</kbd> <kbd>PageUp</kbd> <kbd>PageDown</kbd> <kbd>Home</kbd> <kbd>End</kbd> scroll it.</li>
		<li>Controls inside an item are in the tab order while the item is rendered.</li>
	</ul>
	<VirtualList label="Items to try the keys on" count={5000} estimateSize={36} class="frame">
		{#snippet item({ index })}
			<div class="row"><Button size="small">{label(index)}</Button></div>
		{/snippet}
	</VirtualList>
</Story>

<Story name="Long content" asChild>
	<div class="narrow">
		<VirtualList label="Long items in 320 pixels" count={300} estimateSize={48} class="frame">
			{#snippet item({ index })}
				<div class="row">{long(index)}</div>
			{/snippet}
		</VirtualList>
	</div>
</Story>

<style>
	:global(.frame) {
		height: 240px;
		margin-bottom: 16px;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
	}

	:global(.strip) {
		height: 96px;
		margin-bottom: 16px;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
	}

	.row,
	.card,
	.tile {
		display: flex;
		align-items: center;
		padding: 6px 14px;
	}

	.row {
		min-height: 32px;
		border-bottom: 1px solid var(--line);
	}

	.card {
		height: 40px;
		border: 1px solid var(--line-control);
		border-radius: var(--radius-control);
	}

	.tile {
		height: 100%;
		width: 120px;
		justify-content: center;
		border-inline-end: 1px solid var(--line);
	}

	.head,
	.foot {
		margin: 0;
		padding: 8px 14px;
		color: var(--ink-muted);
	}

	.head {
		border-bottom: 1px solid var(--line-strong);
		font-weight: 600;
	}

	.actions {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		margin-bottom: 8px;
	}

	.narrow {
		max-width: 320px;
	}
</style>
