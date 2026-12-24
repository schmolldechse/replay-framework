<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { presence, type DialogPhase } from "./dialog-content-attachment.svelte.ts";
	import { getDialogContext } from "./dialog-context.svelte.ts";
	import { position as placeAtTrigger } from "./dialog-position-attachment.svelte.ts";
	import type { Placement } from "./helpers.ts";
	import type { DialogContentProps } from "./types.ts";
	import "./dialog.css";

	let {
		size = "medium",
		position = "viewport",
		side = "bottom",
		align = "start",
		sideOffset = 8,
		collisionPadding = 12,
		closeOnEscape = true,
		closeOnOutsidePointer,
		onEscapeKeydown,
		escapeKeydownBehavior = "close",
		onInteractOutside,
		onFocusOutside,
		interactOutsideBehavior = "close",
		initialFocus,
		returnFocus,
		restoreFocus = true,
		onOpenAutoFocus,
		onCloseAutoFocus,
		preventScroll,
		restoreScrollDelay = 0,
		preventOverflowTextSelection = true,
		forceMount = false,
		id,
		class: className,
		style,
		children,
		child,
		ref = $bindable(null),
		"aria-label": ariaLabel,
		"aria-labelledby": ariaLabelledby,
		"aria-describedby": ariaDescribedby,
		...restProps
	}: DialogContentProps = $props();

	const dialog = getDialogContext("DialogContent");

	let phase = $state<DialogPhase>();
	let lingering = $state(false);
	let modal = $state<boolean>();
	let placement = $state.raw<Placement>();

	// The trigger points at the content, so it has to know an id of the consumer.
	const identifyKey = createAttachmentKey();
	const identify = () => {
		if (id) dialog.setContentId(id);
	};

	const presenceKey = createAttachmentKey();
	const present = presence({
		get dialog() {
			return dialog;
		},
		setPhase: (next) => (phase = next),
		setLingering: (next) => (lingering = next),
		setModal: (next) => (modal = next),
		settings: () => ({
			closeOnEscape,
			closeOnOutsidePointer,
			onEscapeKeydown,
			escapeKeydownBehavior,
			onInteractOutside,
			onFocusOutside,
			interactOutsideBehavior,
			initialFocus,
			returnFocus,
			restoreFocus,
			onOpenAutoFocus,
			onCloseAutoFocus,
			preventScroll,
			restoreScrollDelay,
			preventOverflowTextSelection
		})
	});

	const positionKey = createAttachmentKey();
	const follow = placeAtTrigger(
		() =>
			position === "trigger"
				? { open: dialog.open, anchor: dialog.trigger, side, align, sideOffset, collisionPadding }
				: undefined,
		(next) => (placement = next)
	);

	const geometry = $derived(
		[
			style,
			`--dialog-depth: ${dialog.depth}`,
			`--dialog-nested-count: ${dialog.nestedCount}`,
			placement && `left: ${placement.x}px; top: ${placement.y}px; max-height: ${placement.maxHeight}px`
		]
			.filter(Boolean)
			.join("; ")
	);

	const attributes = $derived({
		...restProps,
		id: dialog.contentId,
		class: className,
		style: geometry,
		tabindex: -1,
		"aria-label": ariaLabel,
		"aria-labelledby": ariaLabelledby ?? (ariaLabel ? undefined : dialog.titleId),
		"aria-describedby": ariaDescribedby ?? dialog.descriptionId,
		"data-component": "dialog-content",
		"data-state": dialog.open ? "open" : "closed",
		"data-modal": (modal ?? dialog.modal) ? "true" : "false",
		"data-size": size,
		"data-position": position,
		"data-side": position === "trigger" ? (placement?.side ?? side) : undefined,
		"data-nested": dialog.depth > 0 ? "" : undefined,
		"data-nested-open": dialog.nestedCount > 0 ? "" : undefined,
		"data-unplaced": position === "trigger" && !placement ? "" : undefined,
		"data-starting-style": phase === "starting" ? "" : undefined,
		"data-ending-style": phase === "ending" ? "" : undefined,
		[identifyKey]: identify,
		// In this order: the dialog is shown before it is measured.
		[presenceKey]: present,
		[positionKey]: follow
	});

	const mounted = $derived(forceMount || dialog.open || lingering);
</script>

{#if child}
	{@render child({ props: attributes, open: dialog.open })}
{:else}
	<dialog bind:this={ref} {...attributes}>
		{#if mounted}
			{@render children?.()}
		{/if}
	</dialog>
{/if}
