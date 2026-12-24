<script lang="ts">
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxDescriptionProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: ComboboxDescriptionProps = $props();

	const combobox = getComboboxContext("ComboboxDescription");

	const attributes = $derived({
		...restProps,
		id: combobox.descriptionId,
		class: className,
		"data-component": "combobox-description"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<p bind:this={ref} {...attributes}>{@render children?.()}</p>
{/if}

<style>
	:global([data-component="combobox-description"]) {
		margin: 0;
		padding-top: 4px;
		color: var(--ink-muted);
		font-size: 0.8125rem;
	}
</style>
