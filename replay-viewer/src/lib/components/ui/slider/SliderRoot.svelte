<script lang="ts">
	import { keyValue, moved, nearest, offset, percent, snap, ticks, valueAt } from "./helpers.ts";
	import { setSliderContext } from "./slider-context.svelte.ts";
	import type { SliderRootProps } from "./types.ts";

	let {
		type,
		value = $bindable(),
		onValueChange,
		onValueCommit,
		autoSort = true,
		min = 0,
		max = 100,
		step = 1,
		orientation = "horizontal",
		dir = "ltr",
		disabled = false,
		thumbPositioning = "contain",
		trackPadding,
		class: className,
		children,
		child,
		ref = $bindable(null),
		onpointerdown,
		onpointermove,
		onpointerup,
		onpointercancel,
		onkeyup,
		...restProps
	}: SliderRootProps = $props();

	const scale = $derived({ min, max, step });
	const values = $derived(Array.isArray(value) ? value : [value ?? min]);
	const tickItems = $derived(ticks(scale).map((tick, index) => ({ value: tick, index })));
	const vertical = $derived(orientation === "vertical");
	const contain = $derived(thumbPositioning === "contain");

	const elements: (HTMLElement | undefined)[] = [];
	let dragging = $state<number>();
	let focused = $state<number>();

	const current = () => (type === "multiple" ? values : values[0]!);
	const report = (callback: unknown) => (callback as ((value: number | number[]) => void) | undefined)?.(current());

	/** Returns where the moved thumb is now. */
	function move(index: number, target: number): number {
		const next = moved(values, index, snap(target, scale), type === "multiple" && autoSort);
		if (next.values.some((entry, at) => entry !== values[at])) {
			value = type === "multiple" ? next.values : next.values[0]!;
			report(onValueChange);
		}
		return next.index;
	}

	function pointed(event: PointerEvent & { currentTarget: HTMLElement }): number {
		const box = event.currentTarget.getBoundingClientRect();
		const length = vertical ? box.height : box.width;
		const thumb = elements.find(Boolean);
		const size = thumb ? (vertical ? thumb.offsetHeight : thumb.offsetWidth) : 0;
		const inset = trackPadding !== undefined ? (length * trackPadding) / 100 : contain ? size / 2 : 0;
		const along = vertical ? box.bottom - event.clientY : dir === "rtl" ? box.right - event.clientX : event.clientX - box.left;
		return valueAt(along, length, inset, scale);
	}

	/** The thumb under the pointer follows it, also when thumbs pass each other. */
	function carry(index: number, target: number) {
		dragging = move(index, target);
		elements[dragging]?.focus({ preventScroll: true });
	}

	function release() {
		if (dragging === undefined) return;
		dragging = undefined;
		report(onValueCommit);
	}

	setSliderContext({
		get orientation() {
			return orientation;
		},
		get disabled() {
			return disabled;
		},
		get min() {
			return min;
		},
		get max() {
			return max;
		},
		get thumbs() {
			return values;
		},
		get tickItems() {
			return tickItems;
		},
		get active() {
			return dragging ?? focused;
		},
		place(target) {
			const side = vertical ? "bottom" : dir === "rtl" ? "right" : "left";
			return `${side}: ${offset(percent(target, scale), contain, trackPadding)}`;
		},
		range() {
			const side = vertical ? "bottom" : dir === "rtl" ? "right" : "left";
			const length = vertical ? "height" : "width";
			const end = offset(percent(Math.max(...values), scale), contain, trackPadding);
			// A single value is a stretch from the start of the track.
			const start = values.length > 1 ? offset(percent(Math.min(...values), scale), contain, trackPadding) : "0%";
			return `${side}: ${start}; ${length}: calc(${end} - ${start})`;
		},
		covers: (tick) => (values.length > 1 ? tick >= Math.min(...values) : true) && tick <= Math.max(...values),
		setThumb: (index, element) => (elements[index] = element),
		setActive: (index) => (focused = index),
		keydown(index, event) {
			if (disabled || event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey) return;
			const target = keyValue(event.key, values[index] ?? min, scale, dir === "rtl");
			if (target === undefined) return;
			event.preventDefault();
			const next = move(index, target);
			if (next !== index) elements[next]?.focus({ preventScroll: true });
		}
	});

	type Handled = PointerEvent & { currentTarget: EventTarget & HTMLSpanElement };

	const attributes = $derived({
		...restProps,
		dir,
		class: className,
		"data-component": "slider",
		"data-orientation": orientation,
		"data-disabled": disabled ? "" : undefined,
		onpointerdown(event: Handled) {
			onpointerdown?.(event);
			if (disabled || event.defaultPrevented || event.button !== 0) return;
			const pressed = (event.target as Element).closest<HTMLElement>("[data-slider-index]");
			const target = pointed(event);
			const index = pressed ? Number(pressed.dataset.sliderIndex) : nearest(values, target);
			if (elements[index]?.dataset.disabled !== undefined) return;
			// No text is selected while dragging.
			event.preventDefault();
			event.currentTarget.setPointerCapture(event.pointerId);
			dragging = index;
			elements[index]?.focus({ preventScroll: true });
			// A press on a thumb picks it up where it is.
			if (!pressed) carry(index, target);
		},
		onpointermove(event: Handled) {
			onpointermove?.(event);
			if (dragging !== undefined) carry(dragging, pointed(event));
		},
		onpointerup(event: Handled) {
			onpointerup?.(event);
			release();
		},
		onpointercancel(event: Handled) {
			onpointercancel?.(event);
			release();
		},
		// A key commits when it is released, so that holding it commits only once.
		onkeyup(event: KeyboardEvent & { currentTarget: EventTarget & HTMLSpanElement }) {
			onkeyup?.(event);
			if (keyValue(event.key, min, scale, false) !== undefined) report(onValueCommit);
		}
	});

	const content = {
		get tickItems() {
			return tickItems;
		},
		get thumbs() {
			return values;
		}
	};
</script>

{#if child}
	{@render child({ props: attributes, tickItems, thumbs: values })}
{:else}
	<span bind:this={ref} {...attributes}>
		{@render children?.(content)}
	</span>
{/if}

<style>
	:global([data-component="slider"]) {
		--slider-thumb-size: 6px;
		position: relative;
		display: flex;
		box-sizing: border-box;
		width: 100%;
		height: 24px;
		min-width: 0;
		align-items: center;
		cursor: pointer;
		touch-action: pan-y;
		user-select: none;
	}

	/* The track. */
	:global([data-component="slider"]::before) {
		position: absolute;
		inset: 10px 0;
		border-radius: 2px;
		background: color-mix(in srgb, var(--ink) 14%, transparent);
		content: "";
	}

	:global([data-component="slider"][data-orientation="vertical"]) {
		width: 24px;
		height: 100%;
		min-height: 8rem;
		justify-content: center;
		touch-action: pan-x;
	}

	:global([data-component="slider"][data-orientation="vertical"]::before) {
		inset: 0 10px;
	}

	:global([data-component="slider"][data-disabled]) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	@media (forced-colors: active) {
		:global([data-component="slider"]::before) {
			background: GrayText;
		}
	}
</style>
