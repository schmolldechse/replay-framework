<script lang="ts">
	import { getToggleGroupContext } from "./toggle-group-context.svelte.ts";
	import type { ToggleGroupItemProps } from "./types.ts";

	let {
		value,
		disabled = false,
		iconOnly = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		type = "button",
		onclick,
		...restProps
	}: ToggleGroupItemProps = $props();

	const group = getToggleGroupContext("ToggleGroupItem");
	const pressed = $derived(group.isPressed(value));
	const inactive = $derived(disabled || group.disabled);

	function click(event: MouseEvent & { currentTarget: HTMLButtonElement }) {
		onclick?.(event);
		if (!event.defaultPrevented) group.toggle(value);
	}

	const attributes = $derived({
		...restProps,
		type,
		disabled: inactive,
		class: className,
		tabindex: group.tabIndex(value),
		"aria-pressed": pressed,
		"data-component": "toggle-group-item",
		"data-value": value,
		"data-state": pressed ? "on" : "off",
		"data-orientation": group.orientation,
		"data-disabled": inactive ? "" : undefined,
		"data-icon-only": iconOnly ? "" : undefined,
		onclick: click
	});
</script>

{#if child}
	{@render child({ pressed, props: attributes })}
{:else}
	<button bind:this={ref} {...attributes}>
		{@render children?.({ pressed })}
	</button>
{/if}

<style>
	/* A row of keys: joined, each with a 3px lower edge. A pressed key stays
	   down, 2px lower and without its edge, so it does not rely on color. */
	:global([data-component="toggle-group-item"]) {
		position: relative;
		display: inline-flex;
		max-width: 100%;
		min-height: 36px;
		align-items: center;
		justify-content: center;
		gap: 6px;
		border: 1px solid var(--line-control);
		border-bottom-width: 3px;
		background: var(--surface-raised);
		padding: 0 12px 2px;
		color: var(--ink);
		font: 600 0.875rem/1.2 var(--font-sans);
		text-align: center;
		overflow-wrap: anywhere;
		cursor: pointer;
		user-select: none;
		transition:
			background-color 150ms ease,
			border-color 150ms ease;
	}

	:global([data-component="toggle-group-item"]:first-child) {
		border-start-start-radius: var(--radius-control);
	}

	:global([data-component="toggle-group-item"]:last-child) {
		border-end-end-radius: var(--radius-control);
	}

	:global([data-component="toggle-group-item"][data-orientation="horizontal"]:first-child) {
		border-end-start-radius: var(--radius-control);
	}

	:global([data-component="toggle-group-item"][data-orientation="horizontal"]:last-child) {
		border-start-end-radius: var(--radius-control);
	}

	:global([data-component="toggle-group-item"][data-orientation="vertical"]:first-child) {
		border-start-end-radius: var(--radius-control);
	}

	:global([data-component="toggle-group-item"][data-orientation="vertical"]:last-child) {
		border-end-start-radius: var(--radius-control);
	}

	:global([data-component="toggle-group-item"][data-orientation="horizontal"]) {
		margin-inline-start: -1px;
	}

	:global([data-component="toggle-group-item"][data-orientation="vertical"] + [data-component="toggle-group-item"]) {
		margin-top: -1px;
	}

	:global([data-component="toggle-group-item"]:hover:enabled) {
		background: color-mix(in srgb, var(--ink) 5%, var(--surface-raised));
	}

	:global([data-component="toggle-group-item"][data-state="on"]) {
		z-index: 1;
		border-color: var(--accent-edge);
		border-bottom-width: 1px;
		background: var(--accent-subtle);
		padding-bottom: 0;
		color: var(--accent);
	}

	:global([data-component="toggle-group-item"][data-state="on"]:hover:enabled) {
		background: color-mix(in srgb, var(--ink) 5%, var(--accent-subtle));
		color: var(--accent-hover);
	}

	:global([data-component="toggle-group-item"][data-orientation="horizontal"][data-state="on"]) {
		min-height: 34px;
		margin-top: 2px;
	}

	:global([data-component="toggle-group-item"]:focus-visible) {
		z-index: 2;
	}

	:global([data-component="toggle-group-item"]:disabled) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	:global([data-component="toggle-group-item"][data-icon-only]) {
		width: 36px;
		padding-inline: 0;
	}

	:global([data-component="toggle-group-item"] svg) {
		flex: none;
		width: 16px;
		height: 16px;
	}

	:global([data-component="toggle-group"][data-size="compact"] > [data-component="toggle-group-item"]) {
		min-height: 28px;
		gap: 4px;
		padding-inline: 10px;
		font-size: 0.75rem;
	}

	:global(
		[data-component="toggle-group"][data-size="compact"]
			> [data-component="toggle-group-item"][data-orientation="horizontal"][data-state="on"]
	) {
		min-height: 26px;
	}

	:global([data-component="toggle-group"][data-size="compact"] > [data-component="toggle-group-item"][data-icon-only]) {
		width: 28px;
		padding-inline: 0;
	}

	/* `[data-size]` matches every group: it outranks the compact sizes above. */
	@media (pointer: coarse) {
		:global([data-component="toggle-group"][data-size] > [data-component="toggle-group-item"]) {
			min-height: 44px;
		}

		:global(
			[data-component="toggle-group"][data-size]
				> [data-component="toggle-group-item"][data-orientation="horizontal"][data-state="on"]
		) {
			min-height: 42px;
		}

		:global([data-component="toggle-group"][data-size] > [data-component="toggle-group-item"][data-icon-only]) {
			width: 44px;
		}
	}

	@media (forced-colors: active) {
		:global([data-component="toggle-group-item"][data-state="on"]) {
			background: Highlight;
			color: HighlightText;
			forced-color-adjust: none;
		}
	}
</style>
