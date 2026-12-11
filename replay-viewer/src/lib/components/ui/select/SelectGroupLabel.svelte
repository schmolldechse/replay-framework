<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getSelectGroupContext } from "./select-context.svelte.ts";
	import type { SelectGroupLabelProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), ...restProps }: SelectGroupLabelProps = $props();

	const group = getSelectGroupContext("SelectGroupLabel");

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
		"data-component": "select-group-label",
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>{@render children?.()}</div>
{/if}

<style>
	:global([data-component="select-group-label"]) {
		padding: 6px 8px 2px;
		color: var(--ink-muted);
		font-size: 0.75rem;
		font-weight: 600;
	}
</style>
