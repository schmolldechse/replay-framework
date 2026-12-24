<script lang="ts">
	import type { TableSectionProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: TableSectionProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "table-footer"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<tfoot bind:this={ref} {...attributes}>
		{@render children?.()}
	</tfoot>
{/if}

<style>
	:global([data-component="table-footer"]) {
		color: var(--ink-secondary);
		font-weight: 600;
	}
</style>
