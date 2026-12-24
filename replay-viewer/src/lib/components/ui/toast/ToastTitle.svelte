<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getToastItemContext } from "./toast-context.svelte.ts";
	import type { ToastTitleProps } from "./types.ts";

	let { id, children, child, class: className, ref = $bindable(null), ...restProps }: ToastTitleProps = $props();

	const item = getToastItemContext("ToastTitle");
	const registerKey = createAttachmentKey();
	const register: Attachment = (element) => item.addTitle(element.id);

	const attributes = $derived({
		...restProps,
		id: id ?? item.titleId,
		class: className,
		"data-component": "toast-title",
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{#if children}{@render children()}{:else}{item.toast.title}{/if}
	</div>
{/if}

<style>
	:global([data-component="toast-title"]) {
		grid-column: 2;
		grid-row: 1;
		color: var(--ink);
		font: 600 0.875rem/1.45 var(--font-sans);
		overflow-wrap: anywhere;
	}
</style>
