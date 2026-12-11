<script lang="ts">
	import { setSelectGroupContext } from "./select-context.svelte.ts";
	import type { SelectGroupProps } from "./types.ts";

	const uid = $props.id();

	let { class: className, children, child, ref = $bindable(null), ...restProps }: SelectGroupProps = $props();

	let labelled = $state(false);

	setSelectGroupContext({
		labelId: `${uid}-label`,
		setLabelled: (next) => (labelled = next)
	});

	const attributes = $derived({
		...restProps,
		role: "group" as const,
		class: className,
		"aria-labelledby": restProps["aria-labelledby"] ?? (labelled ? `${uid}-label` : undefined),
		"data-component": "select-group"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>{@render children?.()}</div>
{/if}
