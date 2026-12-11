<script lang="ts">
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import { getInputContext } from "./input-context.svelte.ts";
	import type { InputErrorProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: InputErrorProps = $props();

	const field = getInputContext("InputError");

	const attributes = $derived({
		...restProps,
		id: field.errorId,
		class: className,
		role: "alert" as const,
		"data-input-error": ""
	});
</script>

{#if field.invalid}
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
	:global([data-input-error]) {
		display: flex;
		margin: 0;
		align-items: flex-start;
		gap: 6px;
		padding-top: 4px;
		color: var(--failure-text);
		font-size: 0.8125rem;
		font-weight: 600;
	}

	:global([data-input-error] svg) {
		flex: none;
		margin-top: 3px;
	}
</style>
