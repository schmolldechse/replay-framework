<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxInputProps } from "./types.ts";

	let {
		defaultValue = "",
		clearOnDeselect = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		oninput,
		onkeydown,
		onclick,
		onfocus,
		"aria-describedby": describedBy,
		...restProps
	}: ComboboxInputProps = $props();

	const combobox = getComboboxContext("ComboboxInput");

	const register: Attachment<HTMLInputElement> = (element) => {
		combobox.setInput(element);
		// An effect, because it hands a prop on to the root.
		$effect(() => combobox.setClearOnDeselect(clearOnDeselect));
		return () => combobox.setInput(undefined);
	};
	const registerKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLInputElement };

	const attributes = $derived({
		autocomplete: "off" as const,
		spellcheck: false,
		...restProps,
		id: combobox.inputId,
		role: "combobox" as const,
		class: className,
		value: combobox.text ?? defaultValue,
		disabled: combobox.disabled,
		readonly: combobox.readonly,
		"aria-autocomplete": "list" as const,
		"aria-expanded": combobox.open,
		"aria-controls": combobox.listboxId,
		"aria-activedescendant": combobox.open ? combobox.highlighted : undefined,
		"aria-required": combobox.required || undefined,
		"aria-invalid": combobox.invalid || undefined,
		"aria-describedby":
			[combobox.hasDescription && combobox.descriptionId, combobox.invalid && combobox.errorId, describedBy]
				.filter(Boolean)
				.join(" ") || undefined,
		"data-component": "combobox-input",
		"data-state": combobox.open ? "open" : "closed",
		"data-disabled": combobox.disabled ? "" : undefined,
		oninput(event: Handled<Event>) {
			oninput?.(event);
			combobox.write(event.currentTarget.value);
		},
		onkeydown(event: Handled<KeyboardEvent>) {
			onkeydown?.(event);
			combobox.keydown(event);
		},
		onclick(event: Handled<MouseEvent>) {
			onclick?.(event);
			if (!event.defaultPrevented) combobox.setOpen(true);
		},
		// Typing replaces the label of a single value.
		onfocus(event: Handled<FocusEvent>) {
			onfocus?.(event);
			if (combobox.type === "single") event.currentTarget.select();
		},
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<input bind:this={ref} {...attributes} />
{/if}

<style>
	:global([data-component="combobox-input"]) {
		box-sizing: border-box;
		width: 6rem;
		min-width: 6rem;
		height: 24px;
		flex: 1;
		border: 0;
		background: transparent;
		padding: 0;
		color: var(--ink);
		font: 400 0.875rem/1.4 var(--font-sans);
		text-overflow: ellipsis;
		outline: none;
	}

	/* Nothing is typed here: the input takes no line of its own. */
	:global([data-component="combobox"]:is([data-readonly], [data-disabled]) [data-component="combobox-input"]) {
		width: 1px;
		min-width: 1px;
	}

	:global([data-component="combobox-input"]::placeholder) {
		color: var(--ink-muted);
	}

	:global([data-component="combobox-input"]:disabled) {
		cursor: not-allowed;
	}

	@media (pointer: coarse) {
		:global([data-component="combobox-input"]) {
			height: 36px;
		}
	}
</style>
