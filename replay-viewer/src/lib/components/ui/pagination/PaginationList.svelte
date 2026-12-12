<script lang="ts">
	import { getPaginationContext } from "./pagination-context.svelte.ts";
	import type { PaginationListProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: PaginationListProps = $props();

	const pagination = getPaginationContext("PaginationList");

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "pagination-list",
		"data-orientation": pagination.orientation
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<ul bind:this={ref} {...attributes}>
		{@render children?.()}
	</ul>
{/if}

<style>
	:global([data-component="pagination-list"]) {
		display: flex;
		min-width: 0;
		align-items: center;
		justify-content: safe center;
		gap: 2px;
		margin: 0;
		padding: 0;
		list-style: none;
	}

	:global([data-component="pagination-list"] > li) {
		position: relative;
		display: flex;
		flex: none;
		justify-content: center;
	}

	:global([data-component="pagination-list"][data-orientation="vertical"]) {
		flex-direction: column;
	}
</style>
