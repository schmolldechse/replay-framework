<script module lang="ts">
	import type { Snippet } from "svelte";
	import type { ClassValue, HTMLLabelAttributes } from "svelte/elements";

	export interface LabelProps extends Omit<HTMLLabelAttributes, "children" | "class"> {
		class?: ClassValue;
		children?: Snippet;
		/** Renders your own element: spread `props` onto it. */
		child?: Snippet<[{ props: Record<string, unknown> }]>;
		ref?: HTMLLabelElement | null;
	}
</script>

<script lang="ts">
	let { class: className, children, child, ref = $bindable(null), onmousedown, ...restProps }: LabelProps = $props();

	// A double click on a label is meant for its control, not for selecting the words.
	function press(event: MouseEvent & { currentTarget: EventTarget & HTMLLabelElement }) {
		onmousedown?.(event);
		if (event.detail > 1) event.preventDefault();
	}

	const attributes = $derived({ ...restProps, class: className, onmousedown: press, "data-component": "label" });
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<label bind:this={ref} {...attributes}>{@render children?.()}</label>
{/if}

<style>
	:global([data-component="label"]) {
		color: var(--ink);
		font: 600 0.875rem/1.4 var(--font-sans);
	}
</style>
