<script lang="ts">
	import { getSelectContext } from "./select-context.svelte.ts";
	import type { SelectLabelProps } from "./types.ts";

	let {
		class: className,
		children,
		child,
		ref = $bindable(null),
		onclick,
		onmousedown,
		...restProps
	}: SelectLabelProps = $props();

	const select = getSelectContext("SelectLabel");

	const attributes = $derived({
		...restProps,
		id: select.labelId,
		for: select.triggerId,
		class: className,
		"data-component": "select-label",
		// Like the label of a native select: it focuses, and does not open.
		onclick(event: MouseEvent & { currentTarget: EventTarget & HTMLLabelElement }) {
			onclick?.(event);
			if (event.defaultPrevented) return;
			event.preventDefault();
			select.trigger?.focus();
		},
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
	:global([data-component="select"] > [data-component="select-label"]) {
		overflow: hidden;
		grid-area: 1 / 2;
		padding: 0 4px;
		color: var(--select-label-ink);
		font: 600 0.75rem/16px var(--font-sans);
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	:global([data-component="select"][data-state="disabled"] > [data-component="select-label"]) {
		cursor: not-allowed;
	}
</style>
