<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getDialogContext } from "./dialog-context.svelte.ts";
	import type { DialogDescriptionProps } from "./types.ts";

	const uid = $props.id();

	let { id = uid, class: className, children, child, ref = $bindable(null), ...restProps }: DialogDescriptionProps = $props();

	const dialog = getDialogContext("DialogDescription");
	const registerKey = createAttachmentKey();
	const register: Attachment = () => dialog.addDescription(id as string);

	const attributes = $derived({
		...restProps,
		id,
		class: className,
		"data-component": "dialog-description",
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<p bind:this={ref} {...attributes}>
		{@render children?.()}
	</p>
{/if}

<style>
	:global([data-component="dialog-description"]) {
		margin: 0;
		color: var(--ink-secondary);
	}

	/* Outside the body it needs the body's room itself. */
	:global([data-component="dialog-content"] > [data-component="dialog-description"]) {
		padding: 16px 20px 20px;
	}
</style>
