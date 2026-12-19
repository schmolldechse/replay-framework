<script lang="ts">
	import { setCheckboxGroupContext } from "./checkbox-context.svelte.ts";
	import { withItem } from "./helpers.ts";
	import type { CheckboxGroupProps } from "./types.ts";

	let {
		value = $bindable([]),
		onValueChange,
		disabled = false,
		readonly = false,
		required = false,
		name,
		class: className,
		children,
		child,
		ref = $bindable(null),
		"aria-labelledby": ownLabelledBy,
		...restProps
	}: CheckboxGroupProps = $props();

	let labelId = $state<string>();

	setCheckboxGroupContext({
		get value() {
			return value;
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
		get name() {
			return name;
		},
		setItem(item, checked) {
			value = withItem(value, item, checked);
			onValueChange?.(value);
		},
		setLabel(id) {
			labelId = id;
		}
	});

	const attributes = $derived({
		...restProps,
		role: "group" as const,
		class: className,
		"aria-labelledby": ownLabelledBy ?? labelId,
		"data-component": "checkbox-group",
		"data-disabled": disabled ? "" : undefined,
		"data-readonly": readonly ? "" : undefined
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{@render children?.()}
	</div>
{/if}

<style>
	:global([data-component="checkbox-group"]) {
		display: grid;
		justify-items: start;
		gap: 10px;
	}

	/* Keeps the 44px targets of neighbouring boxes apart. */
	@media (pointer: coarse) {
		:global([data-component="checkbox-group"]) {
			gap: 26px;
		}
	}
</style>
