<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getSliderContext } from "./slider-context.svelte.ts";
	import type { SliderThumbProps } from "./types.ts";

	let {
		index,
		disabled = false,
		class: className,
		style,
		children,
		child,
		ref = $bindable(null),
		onkeydown,
		onfocus,
		onblur,
		...restProps
	}: SliderThumbProps = $props();

	const slider = getSliderContext("SliderThumb");

	const inactive = $derived(disabled || slider.disabled);
	const value = $derived(slider.thumbs[index] ?? slider.min);

	const register: Attachment<HTMLElement> = (element) => {
		slider.setThumb(index, element);
		return () => slider.setThumb(index, undefined);
	};
	const registerKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLSpanElement };

	const attributes = $derived({
		...restProps,
		role: "slider" as const,
		tabindex: inactive ? -1 : 0,
		class: className,
		style: [style, slider.place(value)].filter(Boolean).join("; "),
		"aria-valuemin": slider.min,
		"aria-valuemax": slider.max,
		"aria-valuenow": value,
		"aria-orientation": slider.orientation,
		"aria-disabled": inactive || undefined,
		"data-component": "slider-thumb",
		"data-slider-index": index,
		"data-orientation": slider.orientation,
		"data-disabled": inactive ? "" : undefined,
		"data-active": slider.active === index ? "" : undefined,
		onkeydown(event: Handled<KeyboardEvent>) {
			onkeydown?.(event);
			if (!inactive) slider.keydown(index, event);
		},
		onfocus(event: Handled<FocusEvent>) {
			onfocus?.(event);
			slider.setActive(index);
		},
		onblur(event: Handled<FocusEvent>) {
			onblur?.(event);
			slider.setActive(undefined);
		},
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes}>{@render children?.()}</span>
{/if}

<style>
	/* A playhead, as under a table. */
	:global([data-component="slider-thumb"]) {
		position: absolute;
		top: 50%;
		width: var(--slider-thumb-size);
		height: 16px;
		border-radius: 2px;
		background: var(--ink);
		translate: -50% -50%;
		transition:
			height 150ms ease,
			scale 150ms ease;
	}

	:global([data-component="slider"][dir="rtl"] [data-component="slider-thumb"][data-orientation="horizontal"]) {
		translate: 50% -50%;
	}

	/* The target is much wider than the playhead. */
	:global([data-component="slider-thumb"]::after) {
		position: absolute;
		inset: -6px -9px;
		content: "";
	}

	:global([data-component="slider-thumb"][data-orientation="vertical"]) {
		top: auto;
		left: 50%;
		width: 16px;
		height: var(--slider-thumb-size);
		translate: -50% 50%;
	}

	/* Grown with `scale`, so that the measured size stays. */
	:global([data-component="slider-thumb"]:not([data-disabled]):is(:hover, [data-active])) {
		scale: 1.3 1.15;
	}

	:global([data-component="slider-thumb"][data-orientation="vertical"]:not([data-disabled]):is(:hover, [data-active])) {
		scale: 1.15 1.3;
	}

	@media (pointer: coarse) {
		:global([data-component="slider-thumb"]::after) {
			inset: -14px -19px;
		}
	}

	@media (forced-colors: active) {
		:global([data-component="slider-thumb"]) {
			background: CanvasText;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-component="slider-thumb"]) {
			transition: none;
		}
	}
</style>
