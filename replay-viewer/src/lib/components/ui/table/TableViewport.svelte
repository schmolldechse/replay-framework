<script lang="ts">
	import type { TableViewportProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: TableViewportProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		role: "region" as const,
		// Focusable, so that the arrow keys can scroll it.
		tabindex: 0,
		"data-component": "table-viewport"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}

<style>
	/* Positioned, so that hidden text in a cell cannot widen the page. */
	:global([data-component="table-viewport"]) {
		position: relative;
		min-width: 0;
		max-width: 100%;
		overflow: auto;
	}

	/* Inside, so that a frame around the region does not cut the ring off. */
	:global([data-component="table-viewport"]:focus-visible) {
		outline-offset: -3px;
	}
</style>
