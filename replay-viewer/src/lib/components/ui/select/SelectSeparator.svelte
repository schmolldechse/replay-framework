<script lang="ts">
	import type { SelectSeparatorProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: SelectSeparatorProps = $props();

	// A list of options may hold no separator for assistive technology.
	const attributes = $derived({
		...restProps,
		"aria-hidden": true,
		class: className,
		"data-component": "select-separator"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>{@render children?.()}</div>
{/if}

<style>
	:global([data-component="select-separator"]) {
		height: 1px;
		margin: 4px -4px;
		background: var(--line);
	}
</style>
