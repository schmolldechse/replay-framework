<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";
	import { getToastItemContext } from "./toast-context.svelte.ts";
	import type { ToastActionProps } from "./types.ts";

	let { ref = $bindable(null), children, onclick, loading, ...restProps }: ToastActionProps = $props();

	const item = getToastItemContext("ToastAction");
	let pending = $state(false);

	async function click(event: MouseEvent) {
		(onclick as ((event: MouseEvent) => void) | undefined)?.(event);
		const action = item.toast.action;
		if (event.defaultPrevented || !action) return;
		pending = true;
		try {
			await action.onAction();
			if (action.dismissOnAction ?? true) item.dismiss();
		} finally {
			pending = false;
		}
	}

	const attributes = $derived({
		size: "small",
		...restProps,
		loading: loading || pending,
		loadingLabel: item.toast.action?.label,
		"data-toast-action": "",
		onclick: click
	} as unknown as ToastActionProps);
</script>

<Button bind:ref {...attributes}>
	{#if children}{@render children()}{:else}{item.toast.action?.label}{/if}
</Button>

<style>
	/* At the end of the title; under the text when there is a description. */
	:global([data-component="button"][data-toast-action]) {
		grid-column: 3;
		grid-row: 1;
		margin-block-start: -3px;
		margin-inline: 8px 4px;
		white-space: nowrap;
	}

	:global(
		[data-component="toast-content"]:has(> [data-component="toast-description"]) > [data-component="button"][data-toast-action]
	) {
		grid-column: 2;
		grid-row: 3;
		justify-self: start;
		margin: 8px 0 0;
	}
</style>
