<script lang="ts">
	import { getSelectContext } from "./select-context.svelte.ts";
	import type { SelectDescriptionProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: SelectDescriptionProps = $props();

	const select = getSelectContext("SelectDescription");

	const attributes = $derived({
		...restProps,
		id: select.descriptionId,
		class: className,
		"data-component": "select-description"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<p bind:this={ref} {...attributes}>{@render children?.()}</p>
{/if}

<style>
	:global([data-component="select-description"]) {
		margin: 0;
		padding-top: 4px;
		color: var(--ink-muted);
		font-size: 0.8125rem;
	}
</style>
