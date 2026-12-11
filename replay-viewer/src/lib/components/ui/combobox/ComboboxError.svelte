<script lang="ts">
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxErrorProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: ComboboxErrorProps = $props();

	const combobox = getComboboxContext("ComboboxError");

	const attributes = $derived({
		...restProps,
		id: combobox.errorId,
		class: className,
		role: "alert" as const,
		"data-component": "combobox-error"
	});
</script>

{#if combobox.invalid}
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
	:global([data-component="combobox-error"]) {
		display: flex;
		margin: 0;
		align-items: flex-start;
		gap: 6px;
		padding-top: 4px;
		color: var(--failure-text);
		font-size: 0.8125rem;
		font-weight: 600;
	}

	:global([data-component="combobox-error"] svg) {
		flex: none;
		margin-top: 3px;
	}
</style>
