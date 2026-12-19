<script lang="ts">
	import { getPaginationContext } from "./pagination-context.svelte.ts";
	import type { PaginationStatusProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: PaginationStatusProps = $props();

	const pagination = getPaginationContext("PaginationStatus");

	const status = $derived({ currentPage: pagination.page, pageCount: pagination.pageCount });
	const attributes = $derived({ ...restProps, class: className, "data-component": "pagination-status" });
</script>

{#if child}
	{@render child({ ...status, props: attributes })}
{:else}
	<li bind:this={ref} {...attributes}>
		{#if children}
			{@render children(status)}
		{:else}
			<span aria-hidden="true">{status.currentPage} / {status.pageCount}</span>
			<span class="spoken">Page {status.currentPage} of {status.pageCount}</span>
		{/if}
	</li>
{/if}

<style>
	/* It stands in for the pages, and only when they do not fit. */
	:global([data-component="pagination-list"] > [data-component="pagination-status"]) {
		display: none;
	}

	:global([data-component="pagination"][data-compact] [data-component="pagination-status"]) {
		display: flex;
		min-width: 96px;
		align-items: center;
		color: var(--ink);
		font: 600 0.875rem/1 var(--font-sans);
		font-variant-numeric: tabular-nums;
		white-space: nowrap;
	}

	:global([data-component="pagination"][data-compact] [data-pagination-slot]) {
		display: none;
	}

	.spoken {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}
</style>
