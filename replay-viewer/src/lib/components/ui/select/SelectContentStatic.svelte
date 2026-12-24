<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { presence, type SelectPhase } from "./select-content-attachment.svelte.ts";
	import { getSelectContext, setSelectContentContext } from "./select-context.svelte.ts";
	import type { SelectContentStaticProps } from "./types.ts";
	import "./select.css";

	let {
		preventScroll = false,
		preventOverflowTextSelection = true,
		onEscapeKeydown,
		escapeKeydownBehavior = "close",
		onInteractOutside,
		onFocusOutside,
		interactOutsideBehavior = "close",
		forceMount = false,
		onOpenAutoFocus,
		onCloseAutoFocus,
		trapFocus = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: SelectContentStaticProps = $props();

	const select = getSelectContext("SelectContentStatic");

	let phase = $state<SelectPhase>();
	let lingering = $state(false);
	let scroll = $state.raw({ up: false, down: false });

	setSelectContentContext({
		side: "bottom",
		arrowOffset: undefined,
		get canScrollUp() {
			return scroll.up;
		},
		get canScrollDown() {
			return scroll.down;
		},
		setArrow: () => {},
		setScroll(up, down) {
			scroll = { up, down };
		}
	});

	const presenceKey = createAttachmentKey();
	const present = presence({
		select,
		popover: false,
		setPhase: (next) => (phase = next),
		setLingering: (next) => (lingering = next),
		settings: () => ({
			forceMount,
			preventScroll,
			trapFocus,
			onOpenAutoFocus,
			onCloseAutoFocus,
			onEscapeKeydown,
			escapeKeydownBehavior,
			onInteractOutside,
			onFocusOutside,
			interactOutsideBehavior
		})
	});

	const attributes = $derived({
		...restProps,
		class: className,
		hidden: !forceMount && !select.open && !lingering,
		inert: forceMount && !select.open && !lingering,
		"data-component": "select-content",
		"data-static": "",
		"data-state": select.open ? "open" : "closed",
		"data-side": "bottom",
		"data-no-select": preventOverflowTextSelection ? "" : undefined,
		"data-force-mount": forceMount ? "" : undefined,
		"data-starting-style": phase === "starting" ? "" : undefined,
		"data-ending-style": phase === "ending" ? "" : undefined,
		[presenceKey]: present
	});
</script>

{#if child}
	{@render child({ props: attributes, open: select.open })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}
