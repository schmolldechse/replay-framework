<script lang="ts">
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxLabelProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), onmousedown, ...restProps }: ComboboxLabelProps = $props();

	const combobox = getComboboxContext("ComboboxLabel");

	const attributes = $derived({
		...restProps,
		id: combobox.labelId,
		for: combobox.inputId,
		class: className,
		"data-component": "combobox-label",
		onmousedown(event: MouseEvent & { currentTarget: EventTarget & HTMLLabelElement }) {
			onmousedown?.(event);
			if (event.detail > 1) event.preventDefault();
		}
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<label bind:this={ref} {...attributes}>{@render children?.()}</label>
{/if}

<style>
	:global([data-component="combobox"] > [data-component="combobox-label"]) {
		overflow: hidden;
		grid-area: 1 / 2;
		padding: 0 4px;
		color: var(--combobox-label-ink);
		font: 600 0.75rem/16px var(--font-sans);
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	:global([data-component="combobox"][data-state="disabled"] > [data-component="combobox-label"]) {
		cursor: not-allowed;
	}
</style>
