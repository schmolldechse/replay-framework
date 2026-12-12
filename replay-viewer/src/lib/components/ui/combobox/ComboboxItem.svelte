<script lang="ts">
	import Check from "@lucide/svelte/icons/check";
	import { untrack } from "svelte";
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxItemProps } from "./types.ts";

	const uid = $props.id();

	let {
		value,
		label,
		disabled = false,
		onHighlight,
		onUnhighlight,
		class: className,
		children,
		child,
		ref = $bindable(null),
		onclick,
		onpointermove,
		onmousedown,
		...restProps
	}: ComboboxItemProps = $props();

	const combobox = getComboboxContext("ComboboxItem");

	const selected = $derived(combobox.isSelected(value));
	const highlighted = $derived(combobox.highlighted === uid);
	const inactive = $derived(disabled || combobox.disabled);
	const state = $derived({ selected, highlighted, disabled: inactive });

	/** The words of the item, without the mark of the selection. */
	function text(element: HTMLElement): string {
		const own = element.querySelector("[data-combobox-item-text]") ?? element;
		return own.textContent?.trim().replace(/\s+/g, " ") || value;
	}

	const register: Attachment<HTMLElement> = (element) => {
		const entry = {
			value,
			element,
			label: label ?? text(element),
			get disabled() {
				return untrack(() => disabled);
			}
		};
		return combobox.add(entry);
	};
	const registerKey = createAttachmentKey();

	const announce: Attachment = () => {
		let was = false;
		// An effect, because it calls the consumer when the highlight moves.
		$effect(() => {
			const now = highlighted;
			untrack(() => {
				if (now && !was) onHighlight?.();
				else if (!now && was) onUnhighlight?.();
				was = now;
			});
		});
	};
	const announceKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLDivElement };

	const attributes = $derived({
		...restProps,
		id: uid,
		role: "option" as const,
		class: className,
		"aria-selected": selected,
		"aria-disabled": inactive || undefined,
		"data-component": "combobox-item",
		"data-value": value,
		"data-label": label,
		"data-selected": selected ? "" : undefined,
		"data-highlighted": highlighted ? "" : undefined,
		"data-disabled": inactive ? "" : undefined,
		onclick(event: Handled<MouseEvent>) {
			onclick?.(event);
			if (!event.defaultPrevented && !inactive) combobox.pick(value, "pointer");
		},
		onpointermove(event: Handled<PointerEvent>) {
			onpointermove?.(event);
			if (!event.defaultPrevented && !inactive && !highlighted) combobox.highlight(uid);
		},
		// The focus stays on the input.
		onmousedown(event: Handled<MouseEvent>) {
			onmousedown?.(event);
			event.preventDefault();
		},
		[registerKey]: register,
		[announceKey]: announce
	});
</script>

{#if child}
	{@render child({ props: attributes, ...state })}
{:else}
	<div bind:this={ref} {...attributes}>
		<span data-combobox-item-text>
			{#if children}{@render children(state)}{:else}{label ?? value}{/if}
		</span>
		<Check size={16} strokeWidth={2.75} aria-hidden="true" />
	</div>
{/if}

<style>
	:global([data-component="combobox-item"]) {
		display: flex;
		min-height: 32px;
		align-items: center;
		gap: 8px;
		border-radius: 4px;
		padding: 2px 8px;
		color: var(--ink-secondary);
		cursor: pointer;
	}

	:global([data-component="combobox-item"] > [data-combobox-item-text]) {
		display: flex;
		min-width: 0;
		flex: 1;
		align-items: center;
		gap: 8px;
		overflow-wrap: anywhere;
	}

	:global([data-component="combobox-item"] > svg) {
		flex: none;
		color: var(--accent);
		visibility: hidden;
	}

	:global([data-component="combobox-item"][data-selected]) {
		color: var(--ink);
	}

	:global([data-component="combobox-item"][data-selected] > svg) {
		visibility: visible;
	}

	:global([data-component="combobox-item"][data-highlighted]) {
		background: color-mix(in srgb, var(--ink) 8%, transparent);
		color: var(--ink);
	}

	:global([data-component="combobox-item"][data-disabled]) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	@media (pointer: coarse) {
		:global([data-component="combobox-item"]) {
			min-height: 44px;
		}
	}

	@media (forced-colors: active) {
		:global([data-component="combobox-item"][data-highlighted]) {
			outline: 2px solid Highlight;
			outline-offset: -2px;
		}
	}
</style>
