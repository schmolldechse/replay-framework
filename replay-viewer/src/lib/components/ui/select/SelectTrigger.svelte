<script lang="ts">
	import ChevronDown from "@lucide/svelte/icons/chevron-down";
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getSelectContext } from "./select-context.svelte.ts";
	import type { SelectTriggerProps } from "./types.ts";

	let {
		class: className,
		children,
		child,
		ref = $bindable(null),
		onclick,
		onkeydown,
		"aria-describedby": describedBy,
		...restProps
	}: SelectTriggerProps = $props();

	const select = getSelectContext("SelectTrigger");

	const register: Attachment<HTMLElement> = (element) => {
		select.setTrigger(element);
		return () => select.setTrigger(undefined);
	};
	const registerKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLButtonElement };

	const attributes = $derived({
		...restProps,
		id: select.triggerId,
		type: "button" as const,
		role: "combobox" as const,
		class: className,
		disabled: select.disabled,
		"aria-haspopup": "listbox" as const,
		"aria-expanded": select.open,
		"aria-controls": select.listboxId,
		"aria-required": select.required || undefined,
		"aria-invalid": select.invalid || undefined,
		// The label names the button, so the value is read as its description.
		"aria-describedby": [
			select.valueId,
			select.hasDescription && select.descriptionId,
			select.invalid && select.errorId,
			describedBy
		]
			.filter(Boolean)
			.join(" "),
		"data-component": "select-trigger",
		"data-state": select.open ? "open" : "closed",
		"data-disabled": select.disabled ? "" : undefined,
		"data-placeholder": select.empty ? "" : undefined,
		onclick(event: Handled<MouseEvent>) {
			onclick?.(event);
			if (!event.defaultPrevented) select.setOpen(!select.open);
		},
		onkeydown(event: Handled<KeyboardEvent>) {
			onkeydown?.(event);
			select.keydown(event);
		},
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<button bind:this={ref} {...attributes}>
		{@render children?.()}
		<ChevronDown size={16} aria-hidden="true" />
	</button>
{/if}

<style>
	/* The root draws the top line of the frame, the trigger the rest. */
	:global([data-component="select-trigger"]) {
		display: flex;
		box-sizing: border-box;
		width: 100%;
		min-width: 0;
		height: 28px;
		align-items: center;
		gap: 8px;
		border: var(--select-line-width, 1px) solid var(--select-line, var(--line-control));
		border-top: 0;
		border-radius: 0 0 var(--radius-control) var(--radius-control);
		background: transparent;
		padding: 0 calc(10px - var(--select-line-width, 1px)) 2px calc(12px - var(--select-line-width, 1px));
		color: var(--ink);
		font: 400 0.875rem/1.4 var(--font-sans);
		text-align: start;
		cursor: pointer;
		outline: none;
		transition: border-color 150ms ease;
	}

	:global([data-component="select-trigger"]:disabled) {
		cursor: not-allowed;
	}

	:global([data-component="select-trigger"] > svg) {
		flex: none;
		margin-inline-start: auto;
		color: var(--ink-secondary);
		transition: rotate 150ms ease;
	}

	:global([data-component="select-trigger"][data-state="open"] > svg) {
		rotate: 180deg;
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-component="select-trigger"] > svg) {
			transition: none;
		}
	}
</style>
