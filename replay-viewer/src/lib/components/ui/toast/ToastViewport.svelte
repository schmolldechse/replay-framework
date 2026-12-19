<script lang="ts">
	import { untrack } from "svelte";
	import { createAttachmentKey } from "svelte/attachments";
	import ToastArrow from "./ToastArrow.svelte";
	import ToastPositioner from "./ToastPositioner.svelte";
	import ToastRoot from "./ToastRoot.svelte";
	import { stackLayout } from "./helpers.ts";
	import { getToastProviderContext, setToastViewportContext } from "./toast-context.svelte.ts";
	import { viewport } from "./toast-viewport-attachment.svelte.ts";
	import type { ToastRecord, ToastViewportProps } from "./types.ts";

	const GAP = 8;

	let {
		position = "bottom-end",
		hotkey = "F6",
		children,
		class: className,
		ref = $bindable(null),
		...restProps
	}: ToastViewportProps = $props();

	const provider = getToastProviderContext("ToastViewport");

	let heights = $state.raw<Record<string, number>>({});
	let passFocus: (from: HTMLElement) => void = () => {};

	const toasts = $derived(provider.controller.toasts);
	const stacked = $derived(toasts.filter((toast) => !toast.positioner).toReversed());
	const anchored = $derived(toasts.filter((toast) => toast.positioner));
	const layout = $derived(stackLayout(stacked, heights, provider.limit, GAP));
	const front = $derived(stacked.find((toast) => !toast.ending));
	const frontHeight = $derived(front ? heights[front.id] : undefined);
	// Collapsed, the toasts behind peek out by 10px each.
	const height = $derived.by(() => {
		if (!front) return 0;
		if (provider.expanded) return layout.height;
		const peeking = Math.min(stacked.filter((toast) => !toast.ending).length, provider.limit) - 1;
		return (frontHeight ?? 0) + 10 * peeking;
	});

	setToastViewportContext({
		get position() {
			return position;
		},
		get frontHeight() {
			return frontHeight;
		},
		entry: (id) => layout.entries.get(id),
		height: (id) => heights[id],
		setHeight(id, next) {
			const before = untrack(() => heights);
			if (before[id] === next) return;
			const after = { ...before };
			if (next === undefined) delete after[id];
			else after[id] = next;
			heights = after;
		},
		passFocus: (from) => passFocus(from)
	});

	const attachmentKey = createAttachmentKey();
	const present = viewport({ provider, hotkey: () => hotkey, count: () => toasts.length }, (next) => (passFocus = next));

	const attributes = $derived({
		...restProps,
		class: className,
		popover: "manual" as const,
		tabindex: -1,
		"aria-label": `${provider.label} (${hotkey})`,
		"data-component": "toast-viewport",
		"data-position": position,
		"data-expanded": provider.expanded ? "" : undefined,
		[attachmentKey]: present
	});

	const spoken = (toast: ToastRecord) => [toast.title, toast.description].filter(Boolean).join(". ");
</script>

<!-- Announced from outside the popover, which is not displayed while empty. -->
<div class="announcer" role="status" aria-atomic="false">
	{#each toasts.filter((toast) => toast.priority === "normal" && !toast.ending) as toast (toast.id)}
		<p>{spoken(toast)}</p>
	{/each}
</div>
<div class="announcer" role="alert" aria-atomic="false">
	{#each toasts.filter((toast) => toast.priority === "high" && !toast.ending) as toast (toast.id)}
		<p>{spoken(toast)}</p>
	{/each}
</div>

<section bind:this={ref} {...attributes}>
	<div class="stack" data-toast-stack style:height="{height}px">
		{#each stacked as toast (toast.id)}
			{#if children}
				{@render children(toast)}
			{:else}
				<ToastRoot {toast} />
			{/if}
		{/each}
	</div>
	{#each anchored as toast (toast.id)}
		<ToastPositioner {toast}>
			<ToastArrow />
			{#if children}
				{@render children(toast)}
			{:else}
				<ToastRoot {toast} />
			{/if}
		</ToastPositioner>
	{/each}
</section>

<style>
	.announcer {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	/* The whole window, so that toasts anywhere in it are in the top layer. It
	   lets the pointer through everywhere but on the toasts. */
	section {
		position: fixed;
		inset: 0;
		width: 100%;
		height: 100%;
		max-width: none;
		max-height: none;
		margin: 0;
		overflow: hidden;
		border: 0;
		background: transparent;
		padding: 0;
		color: var(--ink);
		pointer-events: none;
	}

	.stack {
		position: absolute;
		width: min(360px, 100% - 32px);
		pointer-events: auto;
	}

	[data-position^="bottom"] .stack {
		bottom: 16px;
	}

	[data-position^="top"] .stack {
		top: 16px;
	}

	[data-position$="start"] .stack {
		inset-inline-start: 16px;
	}

	[data-position$="end"] .stack {
		inset-inline-end: 16px;
	}
</style>
