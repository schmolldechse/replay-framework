<script lang="ts">
	import type { TableCaptionProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: TableCaptionProps = $props();

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "table-caption"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<caption bind:this={ref} {...attributes}>
		{@render children?.()}
	</caption>
{/if}

<style>
	:global([data-component="table-caption"]) {
		padding: 8px 12px;
		color: var(--ink-muted);
		font-size: 0.75rem;
		text-align: start;
	}
</style>
