<script lang="ts">
	import { getSliderContext } from "./slider-context.svelte.ts";
	import type { SliderTickLabelProps } from "./types.ts";

	let {
		index,
		position,
		class: className,
		style,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: SliderTickLabelProps = $props();

	const slider = getSliderContext("SliderTickLabel");

	const value = $derived(slider.tickItems[index]?.value);

	const attributes = $derived({
		"aria-hidden": true,
		...restProps,
		class: className,
		style: [style, value === undefined ? "display: none" : slider.place(value)].filter(Boolean).join("; "),
		"data-component": "slider-tick-label",
		"data-value": value,
		"data-edge": value === slider.min ? "start" : value === slider.max ? "end" : undefined,
		"data-position": position ?? (slider.orientation === "vertical" ? "right" : "bottom"),
		"data-orientation": slider.orientation,
		"data-disabled": slider.disabled ? "" : undefined,
		"data-selected": value !== undefined && slider.covers(value) ? "" : undefined,
		"data-bounded": value === slider.min || value === slider.max ? "" : undefined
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
	:global([data-component="slider-tick-label"]) {
		position: absolute;
		color: var(--ink-muted);
		font: 400 0.75rem/1.4 var(--font-mono);
		white-space: nowrap;
	}

	:global([data-component="slider-tick-label"][data-orientation="horizontal"]) {
		translate: -50% 0;
	}

	:global([data-component="slider-tick-label"][data-orientation="vertical"]) {
		translate: 0 50%;
	}

	/* The words at the ends stay within the track. */
	:global([data-component="slider-tick-label"][data-orientation="horizontal"][data-edge="start"]) {
		translate: -3px 0;
	}

	:global([data-component="slider-tick-label"][data-orientation="horizontal"][data-edge="end"]) {
		translate: calc(-100% + 3px) 0;
	}

	:global([data-component="slider-tick-label"][data-position="top"]) {
		bottom: 100%;
	}

	:global([data-component="slider-tick-label"][data-position="bottom"]) {
		top: 100%;
	}

	:global([data-component="slider-tick-label"][data-position="left"]) {
		right: 100%;
	}

	:global([data-component="slider-tick-label"][data-position="right"]) {
		left: 100%;
	}
</style>
