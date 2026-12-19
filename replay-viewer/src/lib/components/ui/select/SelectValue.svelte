<script lang="ts">
	import { getSelectContext } from "./select-context.svelte.ts";
	import type { SelectValueProps } from "./types.ts";

	let {
		placeholder = "Choose",
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: SelectValueProps = $props();

	const select = getSelectContext("SelectValue");

	const attributes = $derived({
		...restProps,
		id: select.valueId,
		class: className,
		"data-component": "select-value",
		"data-placeholder": select.empty ? "" : undefined
	});
</script>

{#if child}
	{@render child({ props: attributes, ...select.valueState })}
{:else}
	<span bind:this={ref} {...attributes}>
		{#if children}
			{@render children(select.valueState)}
		{:else}
			{select.empty ? placeholder : select.valueState.labels.join(", ")}
		{/if}
	</span>
{/if}

<style>
	:global([data-component="select-value"]) {
		overflow: hidden;
		min-width: 0;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	:global([data-component="select-value"][data-placeholder]) {
		color: var(--ink-muted);
	}
</style>
