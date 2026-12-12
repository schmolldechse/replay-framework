<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import type { AnchorPlacement } from "./helpers.ts";
	import { setToastPositionerContext } from "./toast-context.svelte.ts";
	import { placeAtElement } from "./toast-position-attachment.svelte.ts";
	import type { ToastPositionerProps } from "./types.ts";

	let {
		toast,
		anchor,
		side,
		align,
		sideOffset,
		collisionPadding,
		children,
		child,
		class: className,
		style,
		ref = $bindable(null),
		...restProps
	}: ToastPositionerProps = $props();

	let placement = $state.raw<AnchorPlacement>();

	const preferred = $derived(side ?? toast.positioner?.side ?? "top");

	setToastPositionerContext({
		get side() {
			return placement?.side ?? preferred;
		},
		get arrow() {
			return placement?.arrow;
		}
	});

	const positionKey = createAttachmentKey();
	const follow = placeAtElement(
		() => ({
			anchor: anchor ?? toast.positioner?.anchor,
			side: preferred,
			align: align ?? toast.positioner?.align ?? "center",
			sideOffset: sideOffset ?? toast.positioner?.sideOffset ?? 10,
			collisionPadding: collisionPadding ?? toast.positioner?.collisionPadding ?? 8
		}),
		(next) => (placement = next)
	);

	const attributes = $derived({
		...restProps,
		class: className,
		style: [style, placement && `left: ${placement.x}px; top: ${placement.y}px`].filter(Boolean).join("; "),
		"data-component": "toast-positioner",
		"data-side": placement?.side ?? preferred,
		"data-unplaced": placement ? undefined : "",
		[positionKey]: follow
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
	:global([data-component="toast-positioner"]) {
		position: fixed;
		width: max-content;
		max-width: min(320px, 100% - 16px);
		pointer-events: auto;
	}

	/* Without an element to sit at, it waits where nothing is. */
	:global([data-component="toast-positioner"][data-unplaced]) {
		visibility: hidden;
		top: 0;
		left: 0;
	}
</style>
