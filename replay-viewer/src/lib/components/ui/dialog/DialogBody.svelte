<script lang="ts">
	import { getDialogContext } from "./dialog-context.svelte.ts";
	import type { DialogBodyProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: DialogBodyProps = $props();

	getDialogContext("DialogBody");

	const attributes = $derived({ ...restProps, class: className, "data-component": "dialog-body" });
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}

<style>
	:global([data-component="dialog-body"]) {
		min-height: 0;
		flex: 1 1 auto;
		overflow: auto;
		padding: 16px 20px 20px;
		overscroll-behavior: contain;
		scrollbar-width: thin;
		scrollbar-color: var(--line-strong) transparent;
	}
</style>
