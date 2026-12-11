<script lang="ts">
	import type { TableCellProps } from "./types.ts";

	let {
		align = "start",
		valueKind = "text",
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: TableCellProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		"data-align": align,
		"data-value-kind": valueKind,
		"data-component": "table-cell"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<td bind:this={ref} {...attributes}>
		{@render children?.()}
	</td>
{/if}

<style>
	:global([data-component="table-cell"]) {
		height: 38px;
		border-bottom: 1px solid var(--line);
		padding: 4px 12px;
		text-align: start;
		white-space: nowrap;
	}

	:global([data-component="table-cell"][data-align="end"]) {
		font-variant-numeric: tabular-nums;
		text-align: end;
	}

	:global([data-component="table-cell"][data-value-kind="record"]) {
		font: 0.8125rem/1.4 var(--font-mono);
	}
</style>
