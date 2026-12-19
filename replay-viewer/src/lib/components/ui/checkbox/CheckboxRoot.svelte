<script lang="ts">
	import Check from "@lucide/svelte/icons/check";
	import Minus from "@lucide/svelte/icons/minus";
	import { findCheckboxGroupContext } from "./checkbox-context.svelte.ts";
	import type { CheckboxRootProps, CheckboxState } from "./types.ts";

	let {
		checked = $bindable(false),
		indeterminate = $bindable(false),
		onCheckedChange,
		onIndeterminateChange,
		disabled = false,
		readonly = false,
		required = false,
		name,
		form,
		value,
		class: className,
		children,
		child,
		ref = $bindable(null),
		onclick,
		onkeydown,
		...restProps
	}: CheckboxRootProps = $props();

	const group = findCheckboxGroupContext();

	const item = $derived.by(() => {
		if (group && value === undefined) throw new Error("A CheckboxRoot inside CheckboxGroup needs a value.");
		return value;
	});
	const isChecked = $derived(group ? group.value.includes(item!) : checked);
	const inactive = $derived(Boolean(group?.disabled || disabled));
	const locked = $derived(Boolean(group?.readonly || readonly));
	const status = $derived<CheckboxState>(indeterminate ? "indeterminate" : isChecked ? "checked" : "unchecked");

	const formName = $derived(group?.name ?? name);
	// A required group is satisfied by any one of its checkboxes.
	const formRequired = $derived(required || Boolean(group?.required && group.value.length === 0));

	function setChecked(next: boolean) {
		if (group) group.setItem(item!, next);
		else checked = next;
		onCheckedChange?.(next);
	}

	function press(event: MouseEvent & { currentTarget: EventTarget & HTMLButtonElement }) {
		onclick?.(event);
		if (event.defaultPrevented || inactive || locked) return;
		// A mixed box becomes checked first, whatever it held underneath.
		if (indeterminate) {
			indeterminate = false;
			onIndeterminateChange?.(false);
			setChecked(true);
		} else {
			setChecked(!isChecked);
		}
	}

	// A button would also react to Enter; a checkbox is toggled with Space only.
	function key(event: KeyboardEvent & { currentTarget: EventTarget & HTMLButtonElement }) {
		onkeydown?.(event);
		if (event.key === "Enter") event.preventDefault();
	}

	const attributes = $derived({
		...restProps,
		type: "button" as const,
		role: "checkbox" as const,
		disabled: inactive,
		form,
		class: className,
		onclick: press,
		onkeydown: key,
		"aria-checked": indeterminate ? ("mixed" as const) : isChecked,
		"aria-readonly": locked ? true : undefined,
		"aria-required": required ? true : undefined,
		"data-component": "checkbox",
		"data-state": status,
		"data-disabled": inactive ? "" : undefined,
		"data-readonly": locked ? "" : undefined
	});

	const view = $derived({ checked: isChecked, indeterminate });
</script>

{#if child}
	{@render child({ props: attributes, ...view })}
{:else}
	<button bind:this={ref} {...attributes}>
		{#if children}
			{@render children(view)}
		{:else if indeterminate}
			<Minus size={12} strokeWidth={5} aria-hidden="true" />
		{:else if isChecked}
			<Check size={12} strokeWidth={5} aria-hidden="true" />
		{/if}
	</button>
{/if}

{#if formName}
	<!-- What the form sees. Focus, as set by form validation, goes to the box. -->
	<input
		class="form-value"
		type="checkbox"
		tabindex="-1"
		aria-hidden="true"
		name={formName}
		value={item ?? "on"}
		{form}
		checked={isChecked && !indeterminate}
		required={formRequired}
		disabled={inactive}
		onfocus={() => ref?.focus()}
	/>
{/if}

<style>
	:global([data-component="checkbox"]) {
		position: relative;
		display: inline-grid;
		width: 18px;
		height: 18px;
		flex: none;
		place-items: center;
		border: 1px solid var(--line-control);
		border-radius: 4px;
		background: transparent;
		padding: 0;
		color: var(--accent);
		cursor: pointer;
		transition: border-color 150ms ease;
	}

	/* A larger target than the drawing, of one size whatever the line width. */
	:global([data-component="checkbox"]::before) {
		position: absolute;
		top: 50%;
		left: 50%;
		width: 26px;
		height: 26px;
		translate: -50% -50%;
		content: "";
	}

	:global([data-component="checkbox"]:hover) {
		border-color: var(--ink-secondary);
	}

	:global([data-component="checkbox"]:not([data-state="unchecked"])) {
		border: 2px solid var(--accent);
	}

	:global([data-component="checkbox"][data-readonly]) {
		border-color: color-mix(in srgb, var(--ink) 14%, transparent);
		color: var(--ink);
		cursor: default;
	}

	:global([data-component="checkbox"][aria-invalid="true"]) {
		border-color: var(--failure);
	}

	:global([data-component="checkbox"][data-disabled]) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	:global([data-component="checkbox"][data-disabled]:hover:not([data-readonly])[data-state="unchecked"]) {
		border-color: var(--line-control);
	}

	/* The `Label` right behind the box takes part in its states. */
	:global([data-component="checkbox"] + [data-component="label"]),
	:global([data-component="checkbox"] + input + [data-component="label"]) {
		font-weight: 400;
		cursor: pointer;
	}

	:global([data-component="checkbox"][data-disabled] + [data-component="label"]),
	:global([data-component="checkbox"][data-disabled] + input + [data-component="label"]) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	.form-value {
		position: absolute;
		width: 18px;
		height: 18px;
		margin: 0;
		opacity: 0;
		pointer-events: none;
		transform: translateX(-100%);
	}

	@media (pointer: coarse) {
		:global([data-component="checkbox"]::before) {
			width: 44px;
			height: 44px;
		}
	}

	@media (forced-colors: active) {
		:global([data-component="checkbox"]) {
			color: CanvasText;
		}
	}
</style>
