<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import type { Placement } from "./helpers.ts";
	import { presence, type TooltipPhase } from "./tooltip-content-attachment.svelte.ts";
	import { getTooltipRootContext, setTooltipContentContext } from "./tooltip-context.svelte.ts";
	import { position } from "./tooltip-position-attachment.svelte.ts";
	import type { TooltipContentProps } from "./types.ts";
	import "./tooltip.css";

	/** The rounded part of a corner, where the arrow cannot sit. */
	const CORNER = 6;

	let {
		side = "top",
		sideOffset = 4,
		align = "center",
		alignOffset = 0,
		avoidCollisions = true,
		collisionBoundary,
		collisionPadding = 0,
		arrowPadding = 0,
		sticky = "partial",
		hideWhenDetached = false,
		updatePositionStrategy = "optimized",
		strategy = "fixed",
		customAnchor,
		onEscapeKeydown,
		escapeKeydownBehavior = "close",
		onInteractOutside,
		onFocusOutside,
		interactOutsideBehavior = "close",
		forceMount = false,
		class: className,
		style,
		children,
		child,
		ref = $bindable(null),
		onpointerenter,
		onpointerleave,
		...restProps
	}: TooltipContentProps = $props();

	const root = getTooltipRootContext("TooltipContent");

	let placement = $state.raw<Placement>();
	let phase = $state<TooltipPhase>();
	let lingering = $state(false);
	let arrow = $state.raw({ width: 0, height: 0 });
	const mounted = $derived(forceMount || root.open || lingering);

	setTooltipContentContext({
		get side() {
			return placement?.side ?? side;
		},
		get arrowOffset() {
			return placement?.arrowOffset;
		},
		setArrow(width, height) {
			arrow = { width, height };
		}
	});

	const presenceKey = createAttachmentKey();
	const present = presence({
		root,
		popover: true,
		setPhase: (next) => (phase = next),
		setLingering: (next) => (lingering = next),
		dismissal: () => ({
			onEscapeKeydown,
			escapeKeydownBehavior,
			onInteractOutside,
			onFocusOutside,
			interactOutsideBehavior
		})
	});

	const positionKey = createAttachmentKey();
	const place = position(
		() => ({
			anchor: customAnchor ?? root.anchor,
			boundary: collisionBoundary,
			strategy,
			update: updatePositionStrategy,
			side,
			sideOffset,
			align,
			alignOffset,
			avoidCollisions,
			collisionPadding,
			arrowPadding: arrowPadding + CORNER,
			sticky,
			arrow
		}),
		(next) => (placement = next)
	);

	const geometry = $derived.by(() => {
		const anchor = root.anchor;
		const values = [`position: ${strategy}`];
		if (placement) {
			values.push(
				`left: ${placement.x}px`,
				`top: ${placement.y}px`,
				`--tooltip-content-transform-origin: ${placement.transformOrigin}`,
				`--tooltip-content-available-width: ${placement.availableWidth}px`,
				`--tooltip-content-available-height: ${placement.availableHeight}px`
			);
			if (anchor) {
				values.push(`--tooltip-anchor-width: ${anchor.offsetWidth}px`, `--tooltip-anchor-height: ${anchor.offsetHeight}px`);
			}
		}
		values.push(`--tooltip-bridge: ${sideOffset + arrow.height}px`);
		return [style, ...values].filter(Boolean).join("; ");
	});

	const attributes = $derived({
		...restProps,
		id: root.contentId,
		role: "tooltip" as const,
		popover: "manual" as const,
		class: className,
		style: geometry,
		"data-component": "tooltip-content",
		"data-state": root.state,
		"data-side": placement?.side ?? side,
		"data-align": align,
		"data-placed": placement && !(hideWhenDetached && placement.detached) ? "" : undefined,
		"data-hoverable": root.hoverable ? "" : undefined,
		"data-starting-style": phase === "starting" ? "" : undefined,
		"data-ending-style": phase === "ending" ? "" : undefined,
		onpointerenter(event: PointerEvent & { currentTarget: EventTarget & HTMLDivElement }) {
			onpointerenter?.(event);
			if (root.hoverable) root.hold();
		},
		onpointerleave(event: PointerEvent & { currentTarget: EventTarget & HTMLDivElement }) {
			onpointerleave?.(event);
			if (root.hoverable && event.pointerType !== "touch") root.leave();
		},
		// In this order: the content is shown before it is measured.
		[presenceKey]: present,
		[positionKey]: place
	});
</script>

{#if mounted}
	{#if child}
		{@render child({ props: attributes, open: root.open })}
	{:else}
		<div bind:this={ref} {...attributes}>
			{@render children?.()}
		</div>
	{/if}
{/if}
