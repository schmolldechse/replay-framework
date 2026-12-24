<script lang="ts">
	import type { TableSectionProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: TableSectionProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "table-body"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<tbody bind:this={ref} {...attributes}>
		{@render children?.()}
	</tbody>
{/if}
