<script lang="ts">
	import { getDialogContext } from "./dialog-context.svelte.ts";
	import type { DialogActionsProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: DialogActionsProps = $props();

	getDialogContext("DialogActions");

	const attributes = $derived({ ...restProps, class: className, "data-component": "dialog-actions" });
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}

<style>
	/* The bar at the foot, a step darker than the dialog. */
	:global([data-component="dialog-actions"]) {
		display: flex;
		flex: none;
		flex-wrap: wrap;
		justify-content: flex-end;
		gap: 8px;
		margin-block-start: auto;
		border-block-start: 1px solid var(--line);
		background: var(--surface-page);
		padding: 12px 20px;
	}
</style>
