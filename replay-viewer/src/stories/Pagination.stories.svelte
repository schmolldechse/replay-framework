<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { PaginationRoot } from "#lib/components/ui/pagination/index.ts";

	const { Story } = defineMeta({
		title: "Components/Pagination",
		component: PaginationRoot,
		parameters: { docs: { description: { component: "Moves through the pages of a collection." } } }
	});
</script>

<script lang="ts">
	import {
		PaginationEllipsis,
		PaginationList,
		PaginationNext,
		PaginationPage,
		PaginationPrevious,
		PaginationStatus,
		PaginationTrack,
		type PaginationItem
	} from "#lib/components/ui/pagination/index.ts";

	let controlled = $state(5);
	let log = $state<string[]>([]);
	const note = (page: number) => (log = [...log.slice(-3), `onPageChange(${page})`]);

	let linked = $state(3);
</script>

{#snippet list(pages: PaginationItem[])}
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
{/snippet}

{#snippet rows()}
	<table class="w-full text-sm">
		<tbody>
			{#each ["Option one", "Option two", "Option three"] as option (option)}
				<tr><td class="py-2">{option}</td><td class="py-2 text-right">Supporting text</td></tr>
			{/each}
		</tbody>
	</table>
{/snippet}

<Story name="Variants" asChild>
	<div class="grid justify-items-start gap-8">
		<p>Line with a playhead</p>
		<PaginationRoot count={480} perPage={20} page={5} label="With a playhead">
			{#snippet children({ pages })}
				{@render list(pages)}
				<PaginationTrack />
			{/snippet}
		</PaginationRoot>
		<p>Line without a playhead</p>
		<PaginationRoot count={480} perPage={20} page={5} label="Without a playhead">
			{#snippet children({ pages })}
				{@render list(pages)}
				<PaginationTrack playhead={false} />
			{/snippet}
		</PaginationRoot>
		<p>No track</p>
		<PaginationRoot count={480} perPage={20} page={5} label="No track">
			{#snippet children({ pages })}
				{@render list(pages)}
			{/snippet}
		</PaginationRoot>
	</div>
</Story>

<Story name="Table edge" asChild>
	<div class="grid max-w-3xl gap-10">
		{#each [false, true] as playhead (playhead)}
			<div>
				<p>{playhead ? "Edge with a playhead" : "Edge"}</p>
				{@render rows()}
				<PaginationRoot count={480} perPage={20} label={playhead ? "Edge with a playhead" : "Edge"}>
					{#snippet children({ pages, range })}
						<PaginationTrack variant="edge" {playhead} />
						<div class="flex w-full flex-wrap items-center justify-between gap-3">
							<span class="text-sm" aria-live="polite">{range.start}–{range.end} of 480</span>
							{@render list(pages)}
						</div>
					{/snippet}
				</PaginationRoot>
			</div>
		{/each}
	</div>
</Story>

<Story name="States" asChild>
	<div class="grid justify-items-start gap-6">
		{#each [["First page", 480, 1, false], ["Last page", 480, 24, false], ["Three pages", 60, 2, false], ["One page, always shown", 12, 1, false], ["No items, always shown", 0, 1, false], ["Disabled", 480, 5, true]] as const as [name, count, page, disabled] (name)}
			<p>{name}</p>
			<PaginationRoot {count} perPage={20} {page} {disabled} alwaysShow label={name}>
				{#snippet children({ pages })}
					{@render list(pages)}
					<PaginationTrack />
				{/snippet}
			</PaginationRoot>
		{/each}
		<p>One page: nothing is rendered below this line.</p>
		<PaginationRoot count={12} perPage={20}>
			{#snippet children({ pages })}
				{@render list(pages)}
			{/snippet}
		</PaginationRoot>
	</div>
</Story>

<Story name="Controlled" asChild>
	<PaginationRoot count={480} perPage={20} bind:page={controlled}>
		{#snippet children({ pages })}
			{@render list(pages)}
			<PaginationTrack />
		{/snippet}
	</PaginationRoot>
	<p data-testid="page">page: {controlled}</p>
	<button type="button" class="underline" onclick={() => (controlled = 12)}>Set page 12</button>
</Story>

<Story name="Callbacks" asChild>
	<PaginationRoot count={480} perPage={20} onPageChange={note}>
		{#snippet children({ pages })}
			{@render list(pages)}
			<PaginationTrack />
		{/snippet}
	</PaginationRoot>
	<p data-testid="log">{log.join(", ") || "Nothing yet"}</p>
</Story>

<Story name="Links" asChild>
	<PaginationRoot
		count={480}
		perPage={20}
		page={linked}
		getHref={(page) => `#page-${page}`}
		onPageChange={(page) => (linked = page)}
	>
		{#snippet children({ pages })}
			{@render list(pages)}
			<PaginationTrack />
		{/snippet}
	</PaginationRoot>
	<p data-testid="page">page: {linked}. Storybook keeps the address as it is.</p>
</Story>

<Story name="Composition" asChild>
	<div class="grid justify-items-start gap-8">
		<p>Own labels, own dots and own status</p>
		<PaginationRoot count={480} perPage={20} page={10} siblingCount={2} boundaryCount={2}>
			{#snippet children({ pages })}
				<PaginationList>
					<PaginationPrevious>
						{#snippet label()}Previous{/snippet}
					</PaginationPrevious>
					{#each pages as item (item.key)}
						{#if item.type === "page"}
							<PaginationPage page={item} />
						{:else}
							<PaginationEllipsis label="Skipped pages">···</PaginationEllipsis>
						{/if}
					{/each}
					<PaginationStatus>
						{#snippet children({ currentPage, pageCount })}{currentPage} of {pageCount}{/snippet}
					</PaginationStatus>
					<PaginationNext>
						{#snippet label()}Next{/snippet}
					</PaginationNext>
				</PaginationList>
				<PaginationTrack label="Jump to page" getValueText={(page, count) => `${page} of ${count}`} />
			{/snippet}
		</PaginationRoot>
		<p>An own element for a page</p>
		<PaginationRoot count={5} label="Own element">
			{#snippet children({ pages })}
				<PaginationList>
					{#each pages as item (item.key)}
						{#if item.type === "page"}
							<PaginationPage page={item}>
								{#snippet child({ props, selected })}
									<button {...props}>{selected ? `[${item.value}]` : item.value}</button>
								{/snippet}
							</PaginationPage>
						{/if}
					{/each}
				</PaginationList>
			{/snippet}
		</PaginationRoot>
	</div>
</Story>

<Story name="Orientation" asChild>
	<PaginationRoot count={200} perPage={20} orientation="vertical">
		{#snippet children({ pages })}
			{@render list(pages)}
			<PaginationTrack />
		{/snippet}
	</PaginationRoot>
</Story>

<Story name="Keyboard" asChild>
	<ul class="mb-6 list-disc pl-5">
		<li>Tab: from button to button, then to the playhead</li>
		<li>Arrow keys, Home, End: between the buttons; with `loop` around the ends</li>
		<li>On the playhead: arrows one page, Page Up and Page Down a tenth, Home and End</li>
		<li>The page of the playhead is taken over when the key is released; Escape gives a drag up</li>
	</ul>
	<PaginationRoot count={2000} perPage={20} loop>
		{#snippet children({ pages })}
			{@render list(pages)}
			<PaginationTrack />
		{/snippet}
	</PaginationRoot>
</Story>

<Story name="Long content" asChild>
	<div class="grid justify-items-start gap-8">
		<p>Four-digit pages</p>
		<PaginationRoot count={50000} perPage={20} page={1234} label="Many pages">
			{#snippet children({ pages })}
				{@render list(pages)}
				<PaginationTrack />
			{/snippet}
		</PaginationRoot>
		<p>In 320px the status stands in for the pages</p>
		<div class="w-80 max-w-full">
			<PaginationRoot count={50000} perPage={20} label="Narrow">
				{#snippet children({ pages })}
					{@render list(pages)}
					<PaginationTrack />
				{/snippet}
			</PaginationRoot>
		</div>
	</div>
</Story>
