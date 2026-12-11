<script lang="ts">
	import { getSliderContext } from "./slider-context.svelte.ts";
	import type { SliderRangeProps } from "./types.ts";

	let { class: className, style, children, child, ref = $bindable(null), ...restProps }: SliderRangeProps = $props();

	const slider = getSliderContext("SliderRange");

	const attributes = $derived({
		...restProps,
		class: className,
		style: [style, slider.range()].filter(Boolean).join("; "),
		"data-component": "slider-range",
		"data-orientation": slider.orientation,
		"data-disabled": slider.disabled ? "" : undefined
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes}>{@render children?.()}</span>
{/if}

<style>
	:global([data-component="slider-range"]) {
		position: absolute;
		top: 10px;
		bottom: 10px;
		border-radius: 2px;
		background: var(--accent);
	}

	:global([data-component="slider-range"][data-orientation="vertical"]) {
		top: auto;
		right: 10px;
		bottom: auto;
		left: 10px;
	}

	@media (forced-colors: active) {
		:global([data-component="slider-range"]) {
			background: Highlight;
		}
	}
</style>
