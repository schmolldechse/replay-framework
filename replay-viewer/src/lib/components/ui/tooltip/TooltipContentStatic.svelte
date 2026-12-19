<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { presence, type TooltipPhase } from "./tooltip-content-attachment.svelte.ts";
	import { getTooltipRootContext, setTooltipContentContext } from "./tooltip-context.svelte.ts";
	import type { TooltipContentStaticProps } from "./types.ts";
	import "./tooltip.css";

	let {
		onEscapeKeydown,
		escapeKeydownBehavior = "close",
		onInteractOutside,
		onFocusOutside,
		interactOutsideBehavior = "close",
		forceMount = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		onpointerenter,
		onpointerleave,
		...restProps
	}: TooltipContentStaticProps = $props();

	const root = getTooltipRootContext("TooltipContentStatic");

	let phase = $state<TooltipPhase>();
	let lingering = $state(false);
	const mounted = $derived(forceMount || root.open || lingering);

	setTooltipContentContext({
		side: "top",
		arrowOffset: undefined,
		setArrow: () => {}
	});

	const presenceKey = createAttachmentKey();
	const present = presence({
		root,
		popover: false,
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

	const attributes = $derived({
		...restProps,
		id: root.contentId,
		role: "tooltip" as const,
		class: className,
		hidden: !root.open && !lingering,
		"data-component": "tooltip-content",
		"data-static": "",
		"data-state": root.state,
		"data-side": "top",
		"data-placed": "",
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
		[presenceKey]: present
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
