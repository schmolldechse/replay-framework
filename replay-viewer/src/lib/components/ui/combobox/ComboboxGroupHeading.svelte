<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getComboboxGroupContext } from "./combobox-context.svelte.ts";
	import type { ComboboxGroupHeadingProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: ComboboxGroupHeadingProps = $props();

	const group = getComboboxGroupContext("ComboboxGroupHeading");

	const register: Attachment = () => {
		group.setLabelled(true);
		return () => group.setLabelled(false);
	};
	const registerKey = createAttachmentKey();

	const attributes = $derived({
		...restProps,
		id: group.labelId,
		role: "presentation" as const,
		class: className,
		"data-component": "combobox-group-heading",
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>{@render children?.()}</div>
{/if}

<style>
	:global([data-component="combobox-group-heading"]) {
		padding: 6px 8px 2px;
		color: var(--ink-muted);
		font-size: 0.75rem;
		font-weight: 600;
	}
</style>
