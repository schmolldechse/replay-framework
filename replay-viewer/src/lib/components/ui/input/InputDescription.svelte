<script lang="ts">
	import { getInputContext } from "./input-context.svelte.ts";
	import type { InputDescriptionProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: InputDescriptionProps = $props();

	const field = getInputContext("InputDescription");

	const attributes = $derived({ ...restProps, id: field.descriptionId, class: className, "data-input-description": "" });
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<p bind:this={ref} {...attributes}>{@render children?.()}</p>
{/if}

<style>
	:global([data-input-description]) {
		margin: 0;
		padding-top: 4px;
		color: var(--ink-muted);
		font-size: 0.8125rem;
	}
</style>
