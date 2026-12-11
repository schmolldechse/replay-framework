<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getToastItemContext } from "./toast-context.svelte.ts";
	import type { ToastDescriptionProps } from "./types.ts";

	let { id, children, child, class: className, ref = $bindable(null), ...restProps }: ToastDescriptionProps = $props();

	const item = getToastItemContext("ToastDescription");
	const registerKey = createAttachmentKey();
	const register: Attachment = (element) => item.addDescription(element.id);

	const attributes = $derived({
		...restProps,
		id: id ?? item.descriptionId,
		class: className,
		"data-component": "toast-description",
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{#if children}{@render children()}{:else}{item.toast.description}{/if}
	</div>
{/if}

<style>
	:global([data-component="toast-description"]) {
		grid-column: 2;
		grid-row: 2;
		color: var(--ink-secondary);
		font-size: 0.8125rem;
		line-height: 1.45;
		overflow-wrap: anywhere;
	}
</style>
