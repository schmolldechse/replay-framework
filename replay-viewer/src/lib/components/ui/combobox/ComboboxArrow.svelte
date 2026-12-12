<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getComboboxContentContext } from "./combobox-context.svelte.ts";
	import type { ComboboxArrowProps } from "./types.ts";

	let {
		width = 10,
		height = 5,
		class: className,
		style,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: ComboboxArrowProps = $props();

	const content = getComboboxContentContext("ComboboxArrow");

	// The list keeps its distance by the height of the arrow.
	const measure: Attachment = () => {
		$effect(() => content.setArrow(width, height));
		return () => content.setArrow(0, 0);
	};
	const measureKey = createAttachmentKey();

	const geometry = $derived.by(() => {
		const sideways = content.side === "left" || content.side === "right";
		const along = content.arrowOffset === undefined ? `calc(50% - ${width / 2}px)` : `${content.arrowOffset}px`;
		return [
			style,
			`width: ${sideways ? height : width}px`,
			`height: ${sideways ? width : height}px`,
			`${sideways ? "top" : "left"}: ${along}`
		]
			.filter(Boolean)
			.join("; ");
	});

	const attributes = $derived({
		...restProps,
		"aria-hidden": true,
		class: className,
		style: geometry,
		"data-component": "combobox-arrow",
		"data-side": content.side,
		[measureKey]: measure
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes}>{@render children?.()}</span>
{/if}

<style>
	:global([data-component="combobox-arrow"]) {
		position: absolute;
		background: var(--line-control);
	}

	:global([data-component="combobox-arrow"][data-side="top"]) {
		top: 100%;
		clip-path: polygon(0 0, 100% 0, 50% 100%);
	}

	:global([data-component="combobox-arrow"][data-side="bottom"]) {
		bottom: 100%;
		clip-path: polygon(50% 0, 100% 100%, 0 100%);
	}

	:global([data-component="combobox-arrow"][data-side="left"]) {
		left: 100%;
		clip-path: polygon(0 0, 100% 50%, 0 100%);
	}

	:global([data-component="combobox-arrow"][data-side="right"]) {
		right: 100%;
		clip-path: polygon(100% 0, 100% 100%, 0 50%);
	}
</style>
