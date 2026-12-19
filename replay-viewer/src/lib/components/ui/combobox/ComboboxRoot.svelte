<script lang="ts">
	import { tick, untrack } from "svelte";
	import type { Attachment } from "svelte/attachments";
	import { setComboboxContext, type ComboboxItemEntry } from "./combobox-context.svelte.ts";
	import { picked, selectedValues, targetIndex, without, type ComboboxValueData } from "./helpers.ts";
	import type { ComboboxChangeSource, ComboboxRootProps, ComboboxState } from "./types.ts";

	const generated = $props.id();

	let {
		id = generated,
		type,
		value = $bindable(),
		onValueChange,
		open = $bindable(false),
		onOpenChange,
		onOpenChangeComplete,
		inputValue = $bindable(""),
		onInputValueChange,
		items,
		disabled = false,
		readonly = false,
		required = false,
		invalid = false,
		hasDescription = false,
		name,
		loop = false,
		scrollAlignment = "nearest",
		closeOnSelect,
		allowDeselect = true,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: ComboboxRootProps = $props();

	let entries = $state.raw<ComboboxItemEntry[]>([]);
	// Kept after an item is filtered away, so that its token keeps its words.
	let labels = $state.raw<Record<string, string>>({});
	let highlighted = $state<string>();
	// Whether the text is the user's, also when it is empty.
	let typed = $state(false);
	let clearOnDeselect = false;
	let control = $state.raw<HTMLElement>();
	let input = $state.raw<HTMLInputElement>();
	let trigger = $state.raw<HTMLElement>();
	let listbox = $state.raw<HTMLElement>();

	// A form reset returns to the first value.
	const initial: ComboboxValueData = Array.isArray(value) ? [...value] : value;

	/** The rendered items as they stand in the list. */
	function ordered(): ComboboxItemEntry[] {
		return [...entries].sort((a, b) =>
			a.element.compareDocumentPosition(b.element) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1
		);
	}

	const selected = $derived(selectedValues(value));
	const selection = $derived(
		selected.map((item) => ({
			value: item,
			label: labels[item] ?? items?.find((entry) => entry.value === item)?.label ?? item
		}))
	);
	const status = $derived<ComboboxState>(disabled ? "disabled" : invalid ? "invalid" : "default");
	const text = $derived(typed || inputValue ? inputValue : type === "single" ? selection[0]?.label : "");

	function change(next: ComboboxValueData, source: ComboboxChangeSource) {
		const result = type === "multiple" ? (next ?? []) : next;
		value = result;
		(onValueChange as ((value: ComboboxValueData, source: ComboboxChangeSource) => void) | undefined)?.(result, source);
	}

	function setText(next: string) {
		if (next === inputValue) return;
		inputValue = next;
		onInputValueChange?.(next);
	}

	function setOpen(next: boolean) {
		if (next === open || (next && (disabled || readonly))) return;
		open = next;
		onOpenChange?.(next);
	}

	function pick(item: string, source: ComboboxChangeSource) {
		if (disabled || readonly) return;
		const next = picked(type, value as ComboboxValueData, item, allowDeselect, selected);
		if (next) {
			change(next.value, source);
			const takenBack = !selectedValues(next.value).includes(item);
			// A single value's label is the text again.
			if (type === "single") typed = false;
			if (type === "single" ? !takenBack || clearOnDeselect : takenBack && clearOnDeselect) setText("");
		}
		if (closeOnSelect ?? type === "single") setOpen(false);
	}

	function remove(item: string, source: ComboboxChangeSource) {
		if (disabled || readonly) return;
		change(type === "multiple" ? without(value as ComboboxValueData, item) : undefined, source);
		if (clearOnDeselect) setText("");
	}

	/** Scrolls the list only, never the page. */
	function reveal(element: HTMLElement) {
		if (!listbox) return;
		const outer = listbox.getBoundingClientRect();
		const inner = element.getBoundingClientRect();
		if (scrollAlignment === "center") listbox.scrollTop += inner.top - outer.top - (outer.height - inner.height) / 2;
		else if (inner.top < outer.top) listbox.scrollTop += inner.top - outer.top;
		else if (inner.bottom > outer.bottom) listbox.scrollTop += inner.bottom - outer.bottom;
	}

	function highlight(entry: ComboboxItemEntry | undefined) {
		highlighted = entry?.element.id;
		if (entry) reveal(entry.element);
	}

	// Which end a list opened by a key starts at, when nothing is selected.
	let edge: "first" | "last" = "first";

	function startHighlight() {
		const enabled = ordered().filter((entry) => !entry.disabled);
		const current = typed ? undefined : enabled.find((entry) => selected.includes(entry.value));
		highlight(current ?? enabled.at(edge === "last" ? -1 : 0));
		edge = "first";
	}

	function write(next: string) {
		typed = true;
		setText(next);
		setOpen(true);
		// The consumer filters the items, so they are there after this.
		void tick().then(() => {
			if (open) startHighlight();
		});
	}

	function keydown(event: KeyboardEvent) {
		if (disabled || readonly || event.defaultPrevented || event.ctrlKey || event.metaKey || event.isComposing) return;
		const key = event.key;

		if (key === "Backspace" && type === "multiple" && !text) {
			const last = selected.at(-1);
			if (last !== undefined) {
				event.preventDefault();
				remove(last, "keyboard");
			}
			return;
		}

		if (!open) {
			if (key === "ArrowDown" || key === "ArrowUp") {
				event.preventDefault();
				edge = key === "ArrowUp" ? "last" : "first";
				setOpen(true);
			} else if (key === "Escape" && text) {
				event.preventDefault();
				typed = true;
				setText("");
			}
			return;
		}

		if (key === "Tab") {
			setOpen(false);
			return;
		}
		if (key === "ArrowUp" && event.altKey) {
			event.preventDefault();
			setOpen(false);
			return;
		}

		const enabled = ordered().filter((entry) => !entry.disabled);
		const current = enabled.findIndex((entry) => entry.element.id === highlighted);
		if (key === "Enter") {
			event.preventDefault();
			const entry = enabled[current];
			if (entry) pick(entry.value, "keyboard");
			return;
		}
		// Home and End move the caret.
		if (key !== "ArrowDown" && key !== "ArrowUp") return;
		const next = targetIndex(key, current, enabled.length, loop);
		if (next === undefined) return;
		event.preventDefault();
		highlight(enabled[next]);
	}

	setComboboxContext({
		get type() {
			return type;
		},
		get open() {
			return open;
		},
		get state() {
			return status;
		},
		get disabled() {
			return disabled;
		},
		get readonly() {
			return readonly;
		},
		get required() {
			return required;
		},
		get invalid() {
			return invalid;
		},
		get hasDescription() {
			return hasDescription;
		},
		get selection() {
			return selection;
		},
		get count() {
			return entries.length;
		},
		get text() {
			return text;
		},
		get highlighted() {
			return highlighted;
		},
		get inputId() {
			return `${id}-input`;
		},
		get labelId() {
			return `${id}-label`;
		},
		get listboxId() {
			return `${id}-listbox`;
		},
		get descriptionId() {
			return `${id}-description`;
		},
		get errorId() {
			return `${id}-error`;
		},
		get anchor() {
			return control ?? input;
		},
		get input() {
			return input;
		},
		get trigger() {
			return trigger;
		},
		get listbox() {
			return listbox;
		},
		setControl: (element) => (control = element),
		setInput: (element) => (input = element),
		setTrigger: (element) => (trigger = element),
		setListbox: (element) => (listbox = element),
		add(entry) {
			// Untracked: an attachment that adds must not re-run when the list changes.
			entries = [...untrack(() => entries), entry];
			labels = { ...untrack(() => labels), [entry.value]: entry.label };
			return () => {
				entries = untrack(() => entries).filter((other) => other !== entry);
				if (untrack(() => highlighted) === entry.element.id) highlighted = undefined;
			};
		},
		isSelected: (item) => selected.includes(item),
		pick,
		remove,
		write,
		setClearOnDeselect: (clear) => (clearOnDeselect = clear),
		highlight: (itemId) => (highlighted = itemId),
		startHighlight,
		setOpen,
		keydown,
		closed() {
			highlighted = undefined;
			// What was typed to search is gone with the list.
			typed = false;
			setText("");
		},
		completed: (state) => onOpenChangeComplete?.(state)
	});

	// A native select carries the value into forms and validation.
	const nativeValues = $derived([...new Set([...(items ?? []).map((entry) => entry.value), ...selected])]);

	const native: Attachment<HTMLSelectElement> = (element) => {
		const form = element.form;
		const reset = () => queueMicrotask(() => change(Array.isArray(initial) ? [...initial] : initial, "reset"));
		form?.addEventListener("reset", reset);
		return () => form?.removeEventListener("reset", reset);
	};

	const attributes = $derived({
		...restProps,
		id,
		class: className,
		"data-component": "combobox",
		"data-state": status,
		"data-disabled": disabled ? "" : undefined,
		"data-readonly": readonly ? "" : undefined,
		"data-required": required ? "" : undefined
	});
</script>

{#snippet form()}
	{#if name !== undefined || required}
		<select
			class="native"
			aria-hidden="true"
			tabindex="-1"
			multiple={type === "multiple"}
			{name}
			{required}
			{disabled}
			onfocus={() => input?.focus()}
			{@attach native}
		>
			{#if type === "single"}
				<option value="" selected={selected.length === 0}></option>
			{/if}
			{#each nativeValues as option (option)}
				<option value={option} selected={selected.includes(option)}>{option}</option>
			{/each}
		</select>
	{/if}
{/snippet}

{#if child}
	{@render child({ props: attributes })}
	{@render form()}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
		{@render form()}
	</div>
{/if}

<style>
	/* The root owns the state of the frame; label and control read these. */
	:global([data-component="combobox"]) {
		--combobox-line: var(--line-control);
		--combobox-line-width: 1px;
		--combobox-label-ink: var(--ink-muted);
		position: relative;
		display: grid;
		min-width: 0;
		align-content: start;
		grid-template-columns: 8px minmax(0, max-content) minmax(8px, 1fr);
	}

	:global([data-component="combobox"] > *) {
		grid-column: 1 / -1;
	}

	/* The top line of the frame is drawn in two corners, left and right of the
	   label. Nothing is painted behind the label, so the gap works on every
	   surface, and without a label the line is closed. */
	:global([data-component="combobox"]::before),
	:global([data-component="combobox"]::after) {
		height: 8px;
		grid-row: 1;
		align-self: end;
		border-top: var(--combobox-line-width) solid var(--combobox-line);
		content: "";
		transition: border-color 150ms ease;
	}

	:global([data-component="combobox"]::before) {
		grid-column: 1;
		border-left: var(--combobox-line-width) solid var(--combobox-line);
		border-top-left-radius: var(--radius-control);
	}

	:global([data-component="combobox"]::after) {
		grid-column: 3;
		border-right: var(--combobox-line-width) solid var(--combobox-line);
		border-top-right-radius: var(--radius-control);
	}

	/* A field of one's own brings its own outline. */
	:global([data-component="combobox"]:not(:has([data-component="combobox-control"]))::before),
	:global([data-component="combobox"]:not(:has([data-component="combobox-control"]))::after) {
		display: none;
	}

	:global([data-component="combobox"]:has([data-component="combobox-control"]:hover)) {
		--combobox-line: var(--ink-secondary);
	}

	:global([data-component="combobox"]:has([data-component="combobox-input"]:focus)) {
		--combobox-line: var(--accent);
		--combobox-line-width: 2px;
		--combobox-label-ink: var(--accent);
	}

	:global([data-component="combobox"][data-readonly]:not(:has([data-component="combobox-input"]:focus))) {
		--combobox-line: color-mix(in srgb, var(--ink) 14%, transparent);
	}

	:global([data-component="combobox"][data-state="invalid"]:has([data-component="combobox-control"])) {
		--combobox-line: var(--failure);
		--combobox-label-ink: var(--failure-text);
	}

	:global([data-component="combobox"][data-state="disabled"]) {
		--combobox-line: var(--line-control);
		opacity: 0.45;
	}

	/* Present for the form, invisible, and under the field for validation hints. */
	.native {
		position: absolute;
		bottom: 0;
		left: 0;
		width: 100%;
		height: 1px;
		margin: 0;
		border: 0;
		padding: 0;
		opacity: 0;
		pointer-events: none;
	}
</style>
