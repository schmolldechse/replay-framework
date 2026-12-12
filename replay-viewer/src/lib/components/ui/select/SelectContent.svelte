<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import type { Placement } from "./helpers.ts";
	import { presence, type SelectPhase } from "./select-content-attachment.svelte.ts";
	import { getSelectContext, setSelectContentContext } from "./select-context.svelte.ts";
	import { position } from "./select-position-attachment.svelte.ts";
	import type { SelectContentProps } from "./types.ts";
	import "./select.css";

	/** The rounded part of a corner, where the arrow cannot sit. */
	const CORNER = 6;
	/** The height of the field's frame above the trigger. */
	const LABEL_LINE = 8;

	let {
		side = "bottom",
		sideOffset = 4,
		align = "start",
		alignOffset = 0,
		matchTriggerWidth = true,
		avoidCollisions = true,
		collisionBoundary,
		collisionPadding = 8,
		arrowPadding = 0,
		sticky = "partial",
		hideWhenDetached = false,
		updatePositionStrategy = "optimized",
		strategy = "fixed",
		customAnchor,
		preventScroll = false,
		preventOverflowTextSelection = true,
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
		...restProps
	}: SelectContentProps = $props();

	const select = getSelectContext("SelectContent");

	let placement = $state.raw<Placement>();
	let phase = $state<SelectPhase>();
	let lingering = $state(false);
	let arrow = $state.raw({ width: 0, height: 0 });
	let scroll = $state.raw({ up: false, down: false });

	setSelectContentContext({
		get side() {
			return placement?.side ?? side;
		},
		get arrowOffset() {
			return placement?.arrowOffset;
		},
		get canScrollUp() {
			return scroll.up;
		},
		get canScrollDown() {
			return scroll.down;
		},
		setArrow(width, height) {
			arrow = { width, height };
		},
		setScroll(up, down) {
			scroll = { up, down };
		}
	});

	const presenceKey = createAttachmentKey();
	const present = presence({
		select,
		popover: true,
		setPhase: (next) => (phase = next),
		setLingering: (next) => (lingering = next),
		settings: () => ({
			forceMount,
			preventScroll,
			trapFocus: false,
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
			open: select.open,
			anchor: customAnchor ?? select.trigger,
			lift: !customAnchor && select.trigger?.dataset.component === "select-trigger" ? LABEL_LINE : 0,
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
		const values = [`position: ${strategy}`];
		if (placement) {
			values.push(
				`left: ${placement.x}px`,
				`top: ${placement.y}px`,
				`--select-content-transform-origin: ${placement.transformOrigin}`,
				`--select-content-available-width: ${placement.availableWidth}px`,
				`--select-content-available-height: ${placement.availableHeight}px`
			);
		}
		const trigger = select.trigger;
		if (placement && trigger) {
			values.push(`--select-anchor-width: ${trigger.offsetWidth}px`, `--select-anchor-height: ${trigger.offsetHeight}px`);
		}
		return [style, ...values].filter(Boolean).join("; ");
	});

	const attributes = $derived({
		...restProps,
		popover: "manual" as const,
		class: className,
		style: geometry,
		inert: forceMount && !select.open && !lingering,
		"data-component": "select-content",
		"data-state": select.open ? "open" : "closed",
		"data-side": placement?.side ?? side,
		"data-align": align,
		"data-match-width": matchTriggerWidth ? "" : undefined,
		"data-no-select": preventOverflowTextSelection ? "" : undefined,
		"data-force-mount": forceMount ? "" : undefined,
		"data-unplaced": !placement || (hideWhenDetached && placement.detached) ? "" : undefined,
		"data-starting-style": phase === "starting" ? "" : undefined,
		"data-ending-style": phase === "ending" || (lingering && !select.open) ? "" : undefined,
		// In this order: the list is shown before it is measured.
		[presenceKey]: present,
		[positionKey]: place
	});
</script>

<!-- Always rendered, so that the trigger knows the labels of the options. -->
{#if child}
	{@render child({ props: attributes, open: select.open })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}
