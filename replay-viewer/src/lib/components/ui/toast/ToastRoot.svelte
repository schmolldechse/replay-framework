<script lang="ts">
	import { untrack } from "svelte";
	import { createAttachmentKey } from "svelte/attachments";
	import ToastAction from "./ToastAction.svelte";
	import ToastClose from "./ToastClose.svelte";
	import ToastContent from "./ToastContent.svelte";
	import ToastDescription from "./ToastDescription.svelte";
	import ToastTitle from "./ToastTitle.svelte";
	import { effectiveDuration, type Swipe } from "./helpers.ts";
	import {
		findToastPositionerContext,
		getToastProviderContext,
		getToastViewportContext,
		setToastItemContext
	} from "./toast-context.svelte.ts";
	import { countdown, departure, measure, swipeable } from "./toast-root-attachment.svelte.ts";
	import type { ToastRootProps, ToastSwipeDirection } from "./types.ts";

	let {
		toast,
		swipeDirection,
		children,
		child,
		class: className,
		style,
		onkeydown,
		ref = $bindable(null),
		...restProps
	}: ToastRootProps = $props();

	const uid = $props.id();
	const provider = getToastProviderContext("ToastRoot");
	const viewport = getToastViewportContext("ToastRoot");
	const anchored = findToastPositionerContext() !== undefined;

	let swipe = $state.raw<Swipe>();
	let titleId = $state<string>();
	let descriptionId = $state<string>();

	const entry = $derived(anchored ? undefined : viewport.entry(toast.id));
	const limited = $derived(entry?.limited ?? false);
	const duration = $derived(effectiveDuration(toast, provider.defaultDuration));
	const directions = $derived.by((): ToastSwipeDirection[] => {
		if (!toast.dismissible || anchored) return [];
		if (swipeDirection) return [swipeDirection].flat();
		return [viewport.position.startsWith("top") ? "up" : "down", viewport.position.endsWith("start") ? "left" : "right"];
	});

	const dismiss = () => provider.controller.dismiss(toast.id);

	setToastItemContext({
		get toast() {
			return toast;
		},
		get titleId() {
			return `${uid}-title`;
		},
		get descriptionId() {
			return `${uid}-description`;
		},
		dismiss,
		addTitle(id) {
			titleId = id;
			return () => (titleId = undefined);
		},
		addDescription(id) {
			descriptionId = id;
			return () => (descriptionId = undefined);
		}
	});

	function keydown(event: KeyboardEvent & { currentTarget: EventTarget & HTMLDivElement }) {
		onkeydown?.(event);
		if (event.key !== "Escape" || event.defaultPrevented || !toast.dismissible) return;
		// A dialog around the toast stays open.
		event.preventDefault();
		event.stopPropagation();
		dismiss();
	}

	const countdownKey = createAttachmentKey();
	const measureKey = createAttachmentKey();
	const departureKey = createAttachmentKey();
	const swipeKey = createAttachmentKey();

	const time = countdown(
		() => ({ duration, revision: toast.revision, paused: provider.paused || limited || toast.ending }),
		dismiss
	);
	const size = measure((height) => viewport.setHeight(toast.id, height));
	const leave = departure(
		() => toast.ending,
		(element) => viewport.passFocus(element),
		() => untrack(() => provider.controller.remove(toast.id))
	);
	const drag = swipeable(
		() => directions,
		(next) => (swipe = next),
		dismiss
	);

	const geometry = $derived(
		[
			style,
			entry && `--toast-index: ${entry.index}`,
			entry && `--toast-offset-y: ${entry.offset}px`,
			viewport.height(toast.id) && `--toast-height: ${viewport.height(toast.id)}px`,
			viewport.frontHeight && `--toast-frontmost-height: ${viewport.frontHeight}px`,
			swipe && `--toast-swipe-movement-x: ${swipe.x}px`,
			swipe && `--toast-swipe-movement-y: ${swipe.y}px`
		]
			.filter(Boolean)
			.join("; ")
	);

	const attributes = $derived({
		...restProps,
		class: className,
		style: geometry,
		role: "group",
		tabindex: 0,
		inert: limited,
		"aria-labelledby": titleId,
		"aria-describedby": descriptionId,
		"data-component": "toast",
		"data-variant": toast.variant,
		"data-state": toast.ending ? "closed" : "open",
		"data-anchored": anchored ? "" : undefined,
		"data-timed": duration === null ? undefined : "",
		"data-expanded": provider.expanded ? "" : undefined,
		"data-behind": entry && entry.index > 0 ? "" : undefined,
		"data-limited": limited ? "" : undefined,
		"data-swiping": swipe && !toast.ending ? "" : undefined,
		"data-swipe-direction": swipe?.direction,
		"data-ending-style": toast.ending ? "" : undefined,
		onkeydown: keydown,
		[countdownKey]: time,
		[measureKey]: size,
		[departureKey]: leave,
		[swipeKey]: drag
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{#if children}
			{@render children()}
		{:else}
			<ToastContent>
				<ToastTitle />
				{#if toast.description}<ToastDescription />{/if}
				{#if toast.action}<ToastAction />{/if}
				{#if toast.dismissible}<ToastClose />{/if}
			</ToastContent>
		{/if}
	</div>
{/if}

<style>
	/* Stacking uses `transform`. Entering, leaving and swiping use `translate`.
	   The lower edge is the time: it runs out, stands, or moves while loading. */
	:global([data-component="toast"]) {
		--toast-tone: var(--ink-secondary);
		--toast-tone-text: var(--ink-secondary);
		position: absolute;
		z-index: calc(100 - var(--toast-index, 0));
		inset-inline: 0;
		bottom: 0;
		height: var(--toast-frontmost-height, auto);
		overflow: hidden;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		box-shadow: var(--overlay-shadow);
		color: var(--ink);
		text-align: start;
		pointer-events: auto;
		touch-action: none;
		transform: translateY(calc(var(--toast-index, 0) * -10px)) scale(calc(1 - var(--toast-index, 0) * 0.04));
		transform-origin: bottom center;
		transition:
			transform 200ms ease,
			translate 200ms ease,
			height 200ms ease,
			opacity 200ms ease;

		@starting-style {
			opacity: 0;
			translate: 0 100%;
		}
	}

	:global([data-component="toast"][data-variant="success"]) {
		--toast-tone: var(--healthy);
		--toast-tone-text: var(--healthy-text);
	}

	:global([data-component="toast"][data-variant="error"]) {
		--toast-tone: var(--failure);
		--toast-tone-text: var(--failure-text);
	}

	:global([data-component="toast"][data-variant="warning"]) {
		--toast-tone: var(--warning);
		--toast-tone-text: var(--warning);
	}

	:global([data-component="toast"][data-variant="info"]),
	:global([data-component="toast"][data-variant="loading"]) {
		--toast-tone: var(--accent);
		--toast-tone-text: var(--accent);
	}

	:global([data-component="toast"]::after) {
		position: absolute;
		bottom: 0;
		left: 0;
		width: 100%;
		height: 3px;
		background: var(--toast-tone);
		content: "";
		transform-origin: left;
	}

	:global([data-component="toast"][data-variant="loading"]:not([data-timed])::after) {
		width: 35%;
		animation: toast-working 1.4s ease-in-out infinite;
	}

	@keyframes -global-toast-working {
		from {
			translate: -100%;
		}
		to {
			translate: 290%;
		}
	}

	:global([data-component="toast"][data-expanded]) {
		height: var(--toast-height, auto);
		transform: translateY(calc(var(--toast-offset-y, 0px) * -1));
	}

	:global([data-component="toast-viewport"][data-position^="top"] [data-component="toast"]) {
		top: 0;
		bottom: auto;
		transform: translateY(calc(var(--toast-index, 0) * 10px)) scale(calc(1 - var(--toast-index, 0) * 0.04));
		transform-origin: top center;

		@starting-style {
			translate: 0 -100%;
		}
	}

	:global([data-component="toast-viewport"][data-position^="top"] [data-component="toast"][data-expanded]) {
		transform: translateY(var(--toast-offset-y, 0px));
	}

	/* Behind the front toast only the card shows. */
	:global([data-component="toast"][data-behind]:not([data-expanded]) > *) {
		opacity: 0;
	}

	:global([data-component="toast"][data-limited]) {
		visibility: hidden;
		opacity: 0;
	}

	:global([data-component="toast"][data-anchored]) {
		position: relative;
		height: auto;
		transform: none;

		@starting-style {
			translate: 0 4px;
		}
	}

	:global([data-component="toast"][data-swiping]) {
		translate: var(--toast-swipe-movement-x) var(--toast-swipe-movement-y);
		user-select: none;
		transition: none;
	}

	:global([data-component="toast"][data-ending-style]) {
		opacity: 0;
		pointer-events: none;
	}

	:global([data-component="toast"][data-ending-style][data-swipe-direction="right"]) {
		translate: 100% 0;
	}

	:global([data-component="toast"][data-ending-style][data-swipe-direction="left"]) {
		translate: -100% 0;
	}

	:global([data-component="toast"][data-ending-style][data-swipe-direction="up"]) {
		translate: 0 -100%;
	}

	:global([data-component="toast"][data-ending-style][data-swipe-direction="down"]) {
		translate: 0 100%;
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-component="toast"]) {
			transition: none;
		}

		/* Without the moving time line. Lines that do not move stay. */
		:global([data-component="toast"][data-timed]::after) {
			display: none;
		}

		:global([data-component="toast"][data-variant="loading"]:not([data-timed])::after) {
			width: 100%;
			animation: none;
		}
	}
</style>
