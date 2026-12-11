<script lang="ts">
	import type { TableRootProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: TableRootProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "table"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<table bind:this={ref} {...attributes}>
		{@render children?.()}
	</table>
{/if}

<style>
	/* Separate borders stay with a sticky head while the rows scroll under it. */
	:global([data-component="table"]) {
		width: 100%;
		border-collapse: separate;
		border-spacing: 0;
		color: var(--ink);
		font: 0.875rem/1.4 var(--font-sans);
		text-align: start;
	}
</style>
