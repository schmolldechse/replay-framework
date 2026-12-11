<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import type { Placement } from "./helpers.ts";
	import { presence, type ComboboxPhase } from "./combobox-content-attachment.svelte.ts";
	import { getComboboxContext, setComboboxContentContext } from "./combobox-context.svelte.ts";
	import { position } from "./combobox-position-attachment.svelte.ts";
	import type { ComboboxContentProps } from "./types.ts";
	import "./combobox.css";

	/** The rounded part of a corner, where the arrow cannot sit. */
	const CORNER = 6;
	/** The height of the field's frame above the control. */
	const LABEL_LINE = 8;

	let {
		side = "bottom",
		sideOffset = 4,
		align = "start",
		alignOffset = 0,
		matchAnchorWidth = true,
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
		onmousedown,
		...restProps
	}: ComboboxContentProps = $props();

	const combobox = getComboboxContext("ComboboxContent");

	let placement = $state.raw<Placement>();
	let phase = $state<ComboboxPhase>();
	let lingering = $state(false);
	let arrow = $state.raw({ width: 0, height: 0 });
	let scroll = $state.raw({ up: false, down: false });

	setComboboxContentContext({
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
		combobox,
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
			open: combobox.open,
			anchor: customAnchor ?? combobox.anchor,
			lift: !customAnchor && combobox.anchor?.dataset.component === "combobox-control" ? LABEL_LINE : 0,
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
				`--combobox-content-transform-origin: ${placement.transformOrigin}`,
				`--combobox-content-available-width: ${placement.availableWidth}px`,
				`--combobox-content-available-height: ${placement.availableHeight}px`
			);
		}
		const anchor = combobox.anchor;
		if (placement && anchor) {
			values.push(`--combobox-anchor-width: ${anchor.offsetWidth}px`, `--combobox-anchor-height: ${anchor.offsetHeight}px`);
		}
		return [style, ...values].filter(Boolean).join("; ");
	});

	const attributes = $derived({
		...restProps,
		onmousedown(event: MouseEvent & { currentTarget: EventTarget & HTMLDivElement }) {
			onmousedown?.(event);
			event.preventDefault();
		},
		popover: "manual" as const,
		class: className,
		style: geometry,
		inert: forceMount && !combobox.open && !lingering,
		"data-component": "combobox-content",
		"data-state": combobox.open ? "open" : "closed",
		"data-side": placement?.side ?? side,
		"data-align": align,
		"data-match-width": matchAnchorWidth ? "" : undefined,
		"data-no-select": preventOverflowTextSelection ? "" : undefined,
		"data-force-mount": forceMount ? "" : undefined,
		"data-unplaced": !placement || (hideWhenDetached && placement.detached) ? "" : undefined,
		"data-starting-style": phase === "starting" ? "" : undefined,
		"data-ending-style": phase === "ending" || (lingering && !combobox.open) ? "" : undefined,
		// In this order: the list is shown before it is measured.
		[presenceKey]: present,
		[positionKey]: place
	});
</script>

<!-- Always rendered, so that the field knows the labels of the options. -->
{#if child}
	{@render child({ props: attributes, open: combobox.open })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}
