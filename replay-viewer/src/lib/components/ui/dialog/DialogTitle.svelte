<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getDialogContext } from "./dialog-context.svelte.ts";
	import type { DialogTitleProps } from "./types.ts";

	const uid = $props.id();

	let {
		level = 2,
		id = uid,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: DialogTitleProps = $props();

	const dialog = getDialogContext("DialogTitle");
	const registerKey = createAttachmentKey();
	const register: Attachment = () => dialog.addTitle(id as string);

	const attributes = $derived({
		...restProps,
		id,
		class: className,
		"data-component": "dialog-title",
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<svelte:element this={`h${level}`} bind:this={ref} {...attributes}>
		{@render children?.()}
	</svelte:element>
{/if}

<style>
	/* The head of the dialog; the room at the end is for the cross. */
	:global([data-component="dialog-title"]) {
		display: flex;
		min-height: 52px;
		flex: none;
		align-items: center;
		margin: 0;
		border-block-end: 1px solid var(--line);
		padding-block: 10px;
		padding-inline: 20px 56px;
		color: var(--ink);
		font: 600 1.125rem/1.3 var(--font-display);
		overflow-wrap: anywhere;
	}
</style>
