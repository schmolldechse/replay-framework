<script lang="ts">
	import type { Attachment } from "svelte/attachments";
	import { getCheckboxGroupContext } from "./checkbox-context.svelte.ts";
	import type { CheckboxGroupLabelProps } from "./types.ts";

	const id = $props.id();

	let { class: className, children, child, ref = $bindable(null), ...restProps }: CheckboxGroupLabelProps = $props();

	const group = getCheckboxGroupContext("CheckboxGroupLabel");

	const attributes = $derived({
		...restProps,
		id,
		class: className,
		"data-checkbox-group-label": "",
		"data-disabled": group.disabled ? "" : undefined
	});

	const register: Attachment = () => {
		group.setLabel(id);
		return () => group.setLabel(undefined);
	};
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes} {@attach register}>{@render children?.()}</span>
{/if}

<style>
	:global([data-checkbox-group-label]) {
		font-size: 0.875rem;
		font-weight: 600;
	}

	:global([data-checkbox-group-label][data-disabled]) {
		opacity: 0.45;
	}
</style>
