<script lang="ts">
	import { setComboboxGroupContext } from "./combobox-context.svelte.ts";
	import type { ComboboxGroupProps } from "./types.ts";

	const uid = $props.id();

	let { class: className, children, child, ref = $bindable(null), ...restProps }: ComboboxGroupProps = $props();

	let labelled = $state(false);

	setComboboxGroupContext({
		labelId: `${uid}-label`,
		setLabelled: (next) => (labelled = next)
	});

	const attributes = $derived({
		...restProps,
		role: "group" as const,
		class: className,
		"aria-labelledby": restProps["aria-labelledby"] ?? (labelled ? `${uid}-label` : undefined),
		"data-component": "combobox-group"
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>{@render children?.()}</div>
{/if}
