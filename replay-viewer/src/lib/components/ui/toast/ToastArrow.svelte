<script lang="ts">
	import { getToastPositionerContext } from "./toast-context.svelte.ts";
	import type { ToastArrowProps } from "./types.ts";

	let {
		width = 12,
		height = 6,
		children,
		child,
		class: className,
		style,
		ref = $bindable(null),
		...restProps
	}: ToastArrowProps = $props();

	const positioner = getToastPositionerContext("ToastArrow");

	const attributes = $derived({
		...restProps,
		class: className,
		style: [
			style,
			`--toast-arrow-width: ${width}px`,
			`--toast-arrow-height: ${height}px`,
			positioner.arrow !== undefined && `--toast-arrow-offset: ${positioner.arrow}px`
		]
			.filter(Boolean)
			.join("; "),
		"aria-hidden": true,
		"data-component": "toast-arrow",
		"data-side": positioner.side
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}

<style>
	/* A triangle on the edge of the toast that faces its element. */
	:global([data-component="toast-arrow"]) {
		position: absolute;
		z-index: 101;
		width: var(--toast-arrow-width);
		height: var(--toast-arrow-height);
		background: var(--line-strong);
		clip-path: polygon(0 0, 100% 0, 50% 100%);
	}

	:global([data-component="toast-arrow"][data-side="top"]) {
		top: 100%;
		left: calc(var(--toast-arrow-offset, 50%) - var(--toast-arrow-width) / 2);
	}

	:global([data-component="toast-arrow"][data-side="bottom"]) {
		bottom: 100%;
		left: calc(var(--toast-arrow-offset, 50%) - var(--toast-arrow-width) / 2);
		rotate: 180deg;
	}

	/* Turned by a quarter, the box is centered on the edge it points away from. */
	:global([data-component="toast-arrow"][data-side="left"]) {
		top: calc(var(--toast-arrow-offset, 50%) - var(--toast-arrow-height) / 2);
		left: calc(100% - (var(--toast-arrow-width) - var(--toast-arrow-height)) / 2);
		rotate: -90deg;
	}

	:global([data-component="toast-arrow"][data-side="right"]) {
		top: calc(var(--toast-arrow-offset, 50%) - var(--toast-arrow-height) / 2);
		right: calc(100% - (var(--toast-arrow-width) - var(--toast-arrow-height)) / 2);
		rotate: 90deg;
	}
</style>
