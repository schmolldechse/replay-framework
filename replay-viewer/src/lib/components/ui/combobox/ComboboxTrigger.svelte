<script lang="ts">
	import ChevronDown from "@lucide/svelte/icons/chevron-down";
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxTriggerProps } from "./types.ts";

	let {
		class: className,
		children,
		child,
		ref = $bindable(null),
		onclick,
		onmousedown,
		...restProps
	}: ComboboxTriggerProps = $props();

	const combobox = getComboboxContext("ComboboxTrigger");

	const register: Attachment<HTMLElement> = (element) => {
		combobox.setTrigger(element);
		return () => combobox.setTrigger(undefined);
	};
	const registerKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLButtonElement };

	const attributes = $derived({
		"aria-label": "Show options",
		...restProps,
		type: "button" as const,
		// The input is the tab stop; the arrow keys open from there.
		tabindex: -1,
		class: className,
		disabled: combobox.disabled || combobox.readonly,
		"aria-expanded": combobox.open,
		"aria-controls": combobox.listboxId,
		"data-component": "combobox-trigger",
		"data-state": combobox.open ? "open" : "closed",
		"data-disabled": combobox.disabled ? "" : undefined,
		onmousedown(event: Handled<MouseEvent>) {
			onmousedown?.(event);
			event.preventDefault();
		},
		onclick(event: Handled<MouseEvent>) {
			onclick?.(event);
			if (event.defaultPrevented) return;
			combobox.input?.focus();
			combobox.setOpen(!combobox.open);
		},
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<button bind:this={ref} {...attributes}>
		{#if children}{@render children()}{:else}<ChevronDown size={16} aria-hidden="true" />{/if}
	</button>
{/if}

<style>
	:global([data-component="combobox-trigger"]) {
		display: inline-grid;
		width: 24px;
		height: 24px;
		flex: none;
		margin-inline-start: auto;
		place-items: center;
		border: 0;
		background: transparent;
		padding: 0;
		color: var(--ink-secondary);
	}

	:global([data-component="combobox-trigger"] > svg) {
		transition: rotate 150ms ease;
	}

	:global([data-component="combobox-trigger"][data-state="open"] > svg) {
		rotate: 180deg;
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-component="combobox-trigger"] > svg) {
			transition: none;
		}
	}
</style>
