<script lang="ts">
	import X from "@lucide/svelte/icons/x";
	import Button from "#lib/components/ui/Button.svelte";
	import { getToastItemContext } from "./toast-context.svelte.ts";
	import type { ToastCloseProps } from "./types.ts";

	let { ref = $bindable(null), children, child, onclick, ...restProps }: ToastCloseProps = $props();

	const item = getToastItemContext("ToastClose");
	const cross = $derived(!children && !child);

	function click(event: MouseEvent) {
		(onclick as ((event: MouseEvent) => void) | undefined)?.(event);
		if (!event.defaultPrevented) item.dismiss();
	}

	const attributes = $derived({
		...(cross ? { size: "icon", variant: "text", "aria-label": "Dismiss" } : {}),
		...restProps,
		child,
		"data-toast-close": cross ? "cross" : "",
		onclick: click
	} as unknown as ToastCloseProps);
</script>

<Button bind:ref {...attributes}>
	{#if children}
		{@render children()}
	{:else}
		<X aria-hidden="true" />
	{/if}
</Button>

<style>
	:global([data-component="button"][data-toast-close]) {
		grid-column: 4;
		grid-row: 1;
		margin-inline-start: 4px;
	}

	:global([data-component="button"][data-toast-close="cross"]) {
		width: 28px;
		min-height: 28px;
		margin-block-start: -4px;
		color: var(--ink-secondary);
	}

	@media (pointer: coarse) {
		:global([data-component="button"][data-toast-close="cross"]) {
			width: 44px;
			min-height: 44px;
			margin-block: -10px -8px;
			margin-inline-end: -6px;
		}
	}
</style>
