<script lang="ts">
	import { getSliderContext } from "./slider-context.svelte.ts";
	import type { SliderTickProps } from "./types.ts";

	let { index, class: className, style, children, child, ref = $bindable(null), ...restProps }: SliderTickProps = $props();

	const slider = getSliderContext("SliderTick");

	const value = $derived(slider.tickItems[index]?.value);

	const attributes = $derived({
		"aria-hidden": true,
		...restProps,
		class: className,
		style: [style, value === undefined ? "display: none" : slider.place(value)].filter(Boolean).join("; "),
		"data-component": "slider-tick",
		"data-value": value,
		"data-orientation": slider.orientation,
		"data-disabled": slider.disabled ? "" : undefined,
		"data-selected": value !== undefined && slider.covers(value) ? "" : undefined,
		"data-bounded": value === slider.min || value === slider.max ? "" : undefined
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes}>{@render children?.()}</span>
{/if}

<style>
	:global([data-component="slider-tick"]) {
		position: absolute;
		top: 17px;
		width: 1px;
		height: 4px;
		background: var(--line-control);
		translate: -50% 0;
	}

	:global([data-component="slider-tick"][data-orientation="vertical"]) {
		top: auto;
		left: 17px;
		width: 4px;
		height: 1px;
		translate: 0 50%;
	}
</style>
