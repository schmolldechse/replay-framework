<script lang="ts">
	import type { TableRowProps } from "./types.ts";

	let { selected = false, class: className, children, child, ref = $bindable(null), ...restProps }: TableRowProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		"data-state": selected ? "selected" : "default",
		"data-component": "table-row"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<tr bind:this={ref} {...attributes}>
		{@render children?.()}
	</tr>
{/if}

<style>
	:global([data-component="table-body"] [data-component="table-row"]:hover) {
		background: var(--surface-hover);
	}

	:global([data-component="table-row"][data-state="selected"]),
	:global([data-component="table-body"] [data-component="table-row"][data-state="selected"]:hover) {
		background: var(--surface-selected);
	}

	@media (forced-colors: active) {
		:global([data-component="table-row"][data-state="selected"]) {
			outline: 2px solid Highlight;
			outline-offset: -2px;
		}
	}
</style>
