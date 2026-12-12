<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxControlProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), onmousedown, ...restProps }: ComboboxControlProps = $props();

	const combobox = getComboboxContext("ComboboxControl");

	const register: Attachment<HTMLElement> = (element) => {
		combobox.setControl(element);
		return () => combobox.setControl(undefined);
	};
	const registerKey = createAttachmentKey();

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "combobox-control",
		// The whole field is the target, beside the tokens and the input too.
		onmousedown(event: MouseEvent & { currentTarget: EventTarget & HTMLDivElement }) {
			onmousedown?.(event);
			if (event.defaultPrevented || event.button !== 0 || combobox.disabled) return;
			if ((event.target as Element).closest("button, input")) return;
			event.preventDefault();
			combobox.input?.focus();
			combobox.setOpen(true);
		},
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>{@render children?.()}</div>
{/if}

<style>
	/* The root draws the top line of the frame, the control the rest. */
	:global([data-component="combobox-control"]) {
		display: flex;
		box-sizing: border-box;
		width: 100%;
		min-width: 0;
		min-height: 28px;
		flex-wrap: wrap;
		align-items: center;
		gap: 6px;
		border: var(--combobox-line-width, 1px) solid var(--combobox-line, var(--line-control));
		border-top: 0;
		border-radius: 0 0 var(--radius-control) var(--radius-control);
		padding: 0 calc(10px - var(--combobox-line-width, 1px)) calc(4px - var(--combobox-line-width, 1px))
			calc(12px - var(--combobox-line-width, 1px));
		cursor: text;
		transition: border-color 150ms ease;
	}

	/* An icon before the input says what is searched. */
	:global([data-component="combobox-control"] > svg) {
		flex: none;
		color: var(--ink-muted);
	}

	:global([data-component="combobox"][data-disabled] [data-component="combobox-control"]) {
		cursor: not-allowed;
	}
</style>
