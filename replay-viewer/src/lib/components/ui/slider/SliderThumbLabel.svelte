<script lang="ts">
	import { getSliderContext } from "./slider-context.svelte.ts";
	import type { SliderThumbLabelProps } from "./types.ts";

	let {
		index,
		position,
		class: className,
		style,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: SliderThumbLabelProps = $props();

	const slider = getSliderContext("SliderThumbLabel");

	const value = $derived(slider.thumbs[index] ?? slider.min);

	const attributes = $derived({
		// The thumb says its value itself.
		"aria-hidden": true,
		...restProps,
		class: className,
		style: [style, slider.place(value)].filter(Boolean).join("; "),
		"data-component": "slider-thumb-label",
		"data-value": value,
		"data-position": position ?? (slider.orientation === "vertical" ? "left" : "top"),
		"data-orientation": slider.orientation,
		"data-disabled": slider.disabled ? "" : undefined,
		"data-active": slider.active === index ? "" : undefined
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes}>
		{#if children}{@render children()}{:else}{value}{/if}
	</span>
{/if}

<style>
	/* The light strip of the tooltip, shown while the thumb is held or focused. */
	:global([data-component="slider-thumb-label"]) {
		position: absolute;
		z-index: 1;
		border-radius: var(--radius-control);
		background: var(--ink);
		padding: 1px 6px;
		color: var(--surface-page);
		font: 600 0.75rem/1.4 var(--font-mono);
		white-space: nowrap;
		pointer-events: none;
		visibility: hidden;
	}

	:global([data-component="slider-thumb-label"][data-active]) {
		visibility: visible;
	}

	:global([data-component="slider-thumb-label"][data-orientation="horizontal"]) {
		translate: -50% 0;
	}

	:global([data-component="slider"][dir="rtl"] [data-component="slider-thumb-label"][data-orientation="horizontal"]) {
		translate: 50% 0;
	}

	:global([data-component="slider-thumb-label"][data-orientation="vertical"]) {
		translate: 0 50%;
	}

	:global([data-component="slider-thumb-label"][data-position="top"]) {
		bottom: calc(100% + 2px);
	}

	:global([data-component="slider-thumb-label"][data-position="bottom"]) {
		top: calc(100% + 2px);
	}

	:global([data-component="slider-thumb-label"][data-position="left"]) {
		right: calc(100% + 2px);
	}

	:global([data-component="slider-thumb-label"][data-position="right"]) {
		left: calc(100% + 2px);
	}

	@media (forced-colors: active) {
		:global([data-component="slider-thumb-label"]) {
			border: 1px solid CanvasText;
		}
	}
</style>
