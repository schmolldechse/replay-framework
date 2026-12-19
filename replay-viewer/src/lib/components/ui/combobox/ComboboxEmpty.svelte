<script lang="ts">
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxEmptyProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: ComboboxEmptyProps = $props();

	const combobox = getComboboxContext("ComboboxEmpty");

	const attributes = $derived({
		...restProps,
		role: "status" as const,
		class: className,
		"data-component": "combobox-empty"
	});
</script>

{#if combobox.count === 0}
	{#if child}
		{@render child({ props: attributes })}
	{:else}
		<div bind:this={ref} {...attributes}>{@render children?.()}</div>
	{/if}
{/if}

<style>
	:global([data-component="combobox-empty"]) {
		padding: 6px 8px;
		color: var(--ink-muted);
	}
</style>
