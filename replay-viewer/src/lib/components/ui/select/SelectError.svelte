<script lang="ts">
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import { getSelectContext } from "./select-context.svelte.ts";
	import type { SelectErrorProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: SelectErrorProps = $props();

	const select = getSelectContext("SelectError");

	const attributes = $derived({
		...restProps,
		id: select.errorId,
		class: className,
		role: "alert" as const,
		"data-component": "select-error"
	});
</script>

{#if select.invalid}
	{#if child}
		{@render child({ props: attributes })}
	{:else}
		<p bind:this={ref} {...attributes}>
			<CircleAlert size={14} aria-hidden="true" />
			<span>{@render children?.()}</span>
		</p>
	{/if}
{/if}

<style>
	:global([data-component="select-error"]) {
		display: flex;
		margin: 0;
		align-items: flex-start;
		gap: 6px;
		padding-top: 4px;
		color: var(--failure-text);
		font-size: 0.8125rem;
		font-weight: 600;
	}

	:global([data-component="select-error"] svg) {
		flex: none;
		margin-top: 3px;
	}
</style>
