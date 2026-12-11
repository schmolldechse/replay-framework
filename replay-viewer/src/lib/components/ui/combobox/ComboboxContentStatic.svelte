<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { presence, type ComboboxPhase } from "./combobox-content-attachment.svelte.ts";
	import { getComboboxContext, setComboboxContentContext } from "./combobox-context.svelte.ts";
	import type { ComboboxContentStaticProps } from "./types.ts";
	import "./combobox.css";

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
		onmousedown,
		...restProps
	}: ComboboxContentStaticProps = $props();

	const combobox = getComboboxContext("ComboboxContentStatic");

	let phase = $state<ComboboxPhase>();
	let lingering = $state(false);
	let scroll = $state.raw({ up: false, down: false });

	setComboboxContentContext({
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
		combobox,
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
		onmousedown(event: MouseEvent & { currentTarget: EventTarget & HTMLDivElement }) {
			onmousedown?.(event);
			event.preventDefault();
		},
		class: className,
		hidden: !forceMount && !combobox.open && !lingering,
		inert: forceMount && !combobox.open && !lingering,
		"data-component": "combobox-content",
		"data-static": "",
		"data-state": combobox.open ? "open" : "closed",
		"data-side": "bottom",
		"data-no-select": preventOverflowTextSelection ? "" : undefined,
		"data-force-mount": forceMount ? "" : undefined,
		"data-starting-style": phase === "starting" ? "" : undefined,
		"data-ending-style": phase === "ending" ? "" : undefined,
		[presenceKey]: present
	});
</script>

{#if child}
	{@render child({ props: attributes, open: combobox.open })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}
