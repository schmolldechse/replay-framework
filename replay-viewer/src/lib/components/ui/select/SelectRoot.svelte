<script lang="ts">
	import { onDestroy, untrack } from "svelte";
	import type { Attachment } from "svelte/attachments";
	import { picked, selectedValues, targetIndex, typeaheadIndex, type SelectValueData } from "./helpers.ts";
	import { setSelectContext, type SelectEdge, type SelectItemEntry } from "./select-context.svelte.ts";
	import type { SelectChangeSource, SelectRootProps, SelectState } from "./types.ts";

	const generated = $props.id();

	let {
		id = generated,
		type,
		value = $bindable(),
		onValueChange,
		open = $bindable(false),
		onOpenChange,
		onOpenChangeComplete,
		items,
		disabled = false,
		required = false,
		invalid = false,
		hasDescription = false,
		name,
		autocomplete,
		loop = false,
		typeahead = true,
		scrollAlignment = "nearest",
		closeOnSelect,
		allowDeselect = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: SelectRootProps = $props();

	let entries = $state.raw<SelectItemEntry[]>([]);
	let highlighted = $state<string>();
	let trigger = $state.raw<HTMLElement>();
	let listbox = $state.raw<HTMLElement>();

	// A form reset returns to the first value.
	const initial: SelectValueData = Array.isArray(value) ? [...value] : value;

	/** The registered items as they stand in the list. */
	function ordered(): SelectItemEntry[] {
		return [...entries].sort((a, b) =>
			a.element.compareDocumentPosition(b.element) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1
		);
	}

	const selected = $derived(selectedValues(value));
	const labels = $derived(
		selected.map(
			(item) =>
				entries.find((entry) => entry.value === item)?.label ?? items?.find((entry) => entry.value === item)?.label ?? item
		)
	);
	const status = $derived<SelectState>(disabled ? "disabled" : invalid ? "invalid" : "default");

	function change(next: SelectValueData, source: SelectChangeSource) {
		const result = type === "multiple" ? (next ?? []) : next;
		value = result;
		(onValueChange as ((value: SelectValueData, source: SelectChangeSource) => void) | undefined)?.(result, source);
	}

	function setOpen(next: boolean) {
		if (next === open || (next && disabled)) return;
		open = next;
		onOpenChange?.(next);
	}

	function pick(item: string, source: SelectChangeSource) {
		const order = ordered().map((entry) => entry.value);
		const next = picked(type, value as SelectValueData, item, allowDeselect, order);
		if (next) change(next.value, source);
		if (closeOnSelect ?? type === "single") setOpen(false);
	}

	/** Scrolls the list only, never the page. */
	function reveal(element: HTMLElement, alignment = scrollAlignment) {
		if (!listbox) return;
		const outer = listbox.getBoundingClientRect();
		const inner = element.getBoundingClientRect();
		if (alignment === "center") listbox.scrollTop += inner.top - outer.top - (outer.height - inner.height) / 2;
		else if (inner.top < outer.top) listbox.scrollTop += inner.top - outer.top;
		else if (inner.bottom > outer.bottom) listbox.scrollTop += inner.bottom - outer.bottom;
	}

	function highlight(entry: SelectItemEntry | undefined) {
		highlighted = entry?.element.id;
		if (entry) reveal(entry.element);
	}

	// Which end a list opened by a key starts at, when nothing is selected.
	let edge: SelectEdge = "first";
	// A match typed while closed.
	let wanted: SelectItemEntry | undefined;

	function startHighlight() {
		const enabled = ordered().filter((entry) => !entry.disabled);
		const current = enabled.find((entry) => selected.includes(entry.value));
		highlight(wanted ?? current ?? enabled.at(edge === "last" ? -1 : 0));
		edge = "first";
		wanted = undefined;
	}

	let typed = "";
	let forget: ReturnType<typeof setTimeout> | undefined;

	function search(letter: string) {
		typed += letter;
		clearTimeout(forget);
		forget = setTimeout(() => (typed = ""), 500);

		const enabled = ordered().filter((entry) => !entry.disabled);
		// Closed, a single select changes its value like a native one.
		const closedSingle = !open && type === "single";
		const from = enabled.findIndex((entry) =>
			closedSingle ? selected.includes(entry.value) : entry.element.id === highlighted
		);
		const found = typeaheadIndex(
			enabled.map((entry) => entry.textValue),
			typed,
			from
		);
		const match = found === undefined ? undefined : enabled[found];
		if (closedSingle) {
			if (match && !selected.includes(match.value)) change(match.value, "keyboard");
		} else if (!open) {
			wanted = match;
			setOpen(true);
		} else if (match) highlight(match);
	}

	function keydown(event: KeyboardEvent) {
		if (disabled || event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey) return;
		const key = event.key;

		if (typeahead && key.length === 1 && (key !== " " || typed !== "")) {
			event.preventDefault();
			search(key);
			return;
		}

		if (!open) {
			if (!["Enter", " ", "ArrowDown", "ArrowUp", "Home", "End"].includes(key)) return;
			event.preventDefault();
			edge = key === "ArrowUp" || key === "End" ? "last" : "first";
			setOpen(true);
			return;
		}

		if (key === "Tab") {
			// From the trigger the browser goes on to the next control.
			trigger?.focus({ preventScroll: true });
			setOpen(false);
			return;
		}

		const enabled = ordered().filter((entry) => !entry.disabled);
		const current = enabled.findIndex((entry) => entry.element.id === highlighted);
		if (key === "Enter" || key === " ") {
			event.preventDefault();
			const entry = enabled[current];
			if (entry) pick(entry.value, "keyboard");
			return;
		}
		const next = targetIndex(key, current, enabled.length, loop);
		if (next === undefined) return;
		event.preventDefault();
		highlight(enabled[next]);
	}

	setSelectContext({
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
		get required() {
			return required;
		},
		get invalid() {
			return invalid;
		},
		get hasDescription() {
			return hasDescription;
		},
		get empty() {
			return selected.length === 0;
		},
		get valueState() {
			return { value: value as SelectValueData, labels, placeholder: selected.length === 0 };
		},
		get highlighted() {
			return highlighted;
		},
		get triggerId() {
			return `${id}-trigger`;
		},
		get labelId() {
			return `${id}-label`;
		},
		get valueId() {
			return `${id}-value`;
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
		get trigger() {
			return trigger;
		},
		get listbox() {
			return listbox;
		},
		setTrigger: (element) => (trigger = element),
		setListbox: (element) => (listbox = element),
		add(entry) {
			// Untracked: an attachment that adds must not re-run when the list changes.
			entries = [...untrack(() => entries), entry];
			return () => {
				entries = untrack(() => entries).filter((other) => other !== entry);
			};
		},
		isSelected: (item) => selected.includes(item),
		pick,
		highlight: (itemId) => (highlighted = itemId),
		startHighlight,
		setOpen,
		keydown,
		completed: (state) => onOpenChangeComplete?.(state)
	});

	// A native select carries the value into forms, validation and autofill.
	const nativeValues = $derived([...new Set([...(items ?? []), ...entries].map((entry) => entry.value).concat(selected))]);

	const native: Attachment<HTMLSelectElement> = (element) => {
		const form = element.form;
		const reset = () => queueMicrotask(() => change(Array.isArray(initial) ? [...initial] : initial, "reset"));
		form?.addEventListener("reset", reset);
		return () => form?.removeEventListener("reset", reset);
	};

	function autofill(event: Event & { currentTarget: HTMLSelectElement }) {
		const chosen = [...event.currentTarget.selectedOptions].map((option) => option.value).filter(Boolean);
		change(type === "multiple" ? chosen : chosen[0], "autofill");
	}

	const attributes = $derived({
		...restProps,
		id,
		class: className,
		"data-component": "select",
		"data-state": status,
		"data-disabled": disabled ? "" : undefined,
		"data-required": required ? "" : undefined
	});

	onDestroy(() => clearTimeout(forget));
</script>

{#snippet form()}
	{#if name !== undefined || required || autocomplete !== undefined}
		<select
			class="native"
			aria-hidden="true"
			tabindex="-1"
			multiple={type === "multiple"}
			{name}
			{required}
			{disabled}
			{autocomplete}
			onchange={autofill}
			onfocus={() => trigger?.focus()}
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
	/* The root owns the state of the frame; label and trigger read these. */
	:global([data-component="select"]) {
		--select-line: var(--line-control);
		--select-line-width: 1px;
		--select-label-ink: var(--ink-muted);
		position: relative;
		display: grid;
		min-width: 0;
		align-content: start;
		grid-template-columns: 8px minmax(0, max-content) minmax(8px, 1fr);
	}

	:global([data-component="select"] > *) {
		grid-column: 1 / -1;
	}

	/* The top line of the frame is drawn in two corners, left and right of the
	   label. Nothing is painted behind the label, so the gap works on every
	   surface, and without a label the line is closed. */
	:global([data-component="select"]::before),
	:global([data-component="select"]::after) {
		height: 8px;
		grid-row: 1;
		align-self: end;
		border-top: var(--select-line-width) solid var(--select-line);
		content: "";
		transition: border-color 150ms ease;
	}

	:global([data-component="select"]::before) {
		grid-column: 1;
		border-left: var(--select-line-width) solid var(--select-line);
		border-top-left-radius: var(--radius-control);
	}

	:global([data-component="select"]::after) {
		grid-column: 3;
		border-right: var(--select-line-width) solid var(--select-line);
		border-top-right-radius: var(--radius-control);
	}

	/* A trigger of one's own brings its own outline. */
	:global([data-component="select"]:not(:has([data-component="select-trigger"]))::before),
	:global([data-component="select"]:not(:has([data-component="select-trigger"]))::after) {
		display: none;
	}

	:global([data-component="select"]:has([data-component="select-trigger"]:hover:enabled)) {
		--select-line: var(--ink-secondary);
	}

	:global([data-component="select"]:has([data-component="select-trigger"]:focus)),
	:global([data-component="select"]:has([data-component="select-trigger"][data-state="open"])) {
		--select-line: var(--accent);
		--select-line-width: 2px;
		--select-label-ink: var(--accent);
	}

	:global([data-component="select"][data-state="invalid"]:has([data-component="select-trigger"])) {
		--select-line: var(--failure);
		--select-label-ink: var(--failure-text);
	}

	:global([data-component="select"][data-state="disabled"]) {
		--select-line: var(--line-control);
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
