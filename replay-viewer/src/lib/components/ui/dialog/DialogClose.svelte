<script lang="ts">
	import X from "@lucide/svelte/icons/x";
	import Button from "#lib/components/ui/Button.svelte";
	import { getDialogContext } from "./dialog-context.svelte.ts";
	import type { DialogCloseProps } from "./types.ts";

	let { ref = $bindable(null), children, child, onclick, ...restProps }: DialogCloseProps = $props();

	const dialog = getDialogContext("DialogClose");
	const corner = $derived(!children && !child);

	function click(event: MouseEvent) {
		(onclick as ((event: MouseEvent) => void) | undefined)?.(event);
		if (!event.defaultPrevented) dialog.setOpen(false, "close");
	}

	const attributes = $derived({
		...(corner ? { size: "icon", variant: "text", "aria-label": "Close" } : {}),
		...restProps,
		child,
		"data-dialog-close": corner ? "corner" : "",
		onclick: click
	} as unknown as DialogCloseProps);
</script>

<Button bind:ref {...attributes}>
	{#if children}
		{@render children()}
	{:else}
		<X aria-hidden="true" />
	{/if}
</Button>

<style>
	/* The head is 52px high, and the button sits in its middle. */
	:global([data-component="button"][data-dialog-close="corner"]) {
		position: absolute;
		inset-block-start: 8px;
		inset-inline-end: 8px;
		color: var(--ink-secondary);
	}

	@media (pointer: coarse) {
		:global([data-component="button"][data-dialog-close="corner"]) {
			inset-block-start: 4px;
			inset-inline-end: 4px;
		}
	}
</style>
