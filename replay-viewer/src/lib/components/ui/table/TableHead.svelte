<script lang="ts">
	import type { TableHeadProps } from "./types.ts";

	let {
		align = "start",
		scope = "col",
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: TableHeadProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		scope,
		"data-align": align,
		"data-component": "table-head"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<th bind:this={ref} {...attributes}>
		{@render children?.()}
	</th>
{/if}

<style>
	:global([data-component="table-head"]) {
		position: sticky;
		z-index: 1;
		top: 0;
		height: 34px;
		border-bottom: 1px solid var(--line-strong);
		background: var(--table-surface, var(--surface-page));
		padding: 0 12px;
		color: var(--ink-muted);
		font-size: 0.75rem;
		font-weight: 600;
		text-align: start;
		white-space: nowrap;
	}

	:global([data-component="table-head"][data-align="end"]) {
		text-align: end;
	}
</style>
