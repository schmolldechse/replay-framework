<script lang="ts">
	import { getTabsContext, getTabsListContext } from "./tabs-context.svelte.ts";
	import type { TabsTriggerProps } from "./types.ts";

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
	}: TabsTriggerProps = $props();

	const tabs = getTabsContext("TabsTrigger");
	const list = getTabsListContext("TabsTrigger");
	// svelte-ignore state_referenced_locally (only what it starts with counts)
	tabs.announce(value, disabled || tabs.disabled);

	const selected = $derived(tabs.selected === value);
	const inactive = $derived(disabled || tabs.disabled);

	function click(event: MouseEvent & { currentTarget: HTMLButtonElement }) {
		onclick?.(event);
		if (!event.defaultPrevented) tabs.select(value);
	}

	const attributes = $derived({
		...restProps,
		id: tabs.triggerId(value),
		type,
		role: "tab" as const,
		disabled: inactive,
		class: className,
		tabindex: list.tabIndex(value),
		"aria-selected": selected,
		"aria-controls": tabs.panelId(value),
		"data-component": "tabs-trigger",
		"data-value": value,
		"data-state": selected ? "active" : "inactive",
		"data-orientation": tabs.orientation,
		"data-disabled": inactive ? "" : undefined,
		"data-icon-only": iconOnly ? "" : undefined,
		onclick: click
	});
</script>

{#if child}
	{@render child({ selected, props: attributes })}
{:else}
	<button bind:this={ref} {...attributes}>
		{@render children?.({ selected })}
	</button>
{/if}

<style>
	/* Plain text on a line. A bar on that line marks the selected tab, like a
	   segment on a timeline. */
	:global([data-component="tabs-trigger"]) {
		position: relative;
		display: inline-flex;
		flex: none;
		min-height: 36px;
		align-items: center;
		justify-content: center;
		gap: 6px;
		border: 0;
		background: transparent;
		padding: 0 14px;
		color: var(--ink-secondary);
		font: 600 0.875rem/1.2 var(--font-sans);
		white-space: nowrap;
		cursor: pointer;
		user-select: none;
		transition: color 150ms ease;
	}

	:global([data-component="tabs-trigger"]::after) {
		position: absolute;
		inset: auto 8px 0;
		height: 3px;
		border-radius: var(--radius-mark);
		content: "";
		transition: background-color 150ms ease;
	}

	:global([data-component="tabs-trigger"]:hover:enabled) {
		color: var(--ink);
	}

	:global([data-component="tabs-trigger"]:hover:enabled::after) {
		background: var(--line-control);
	}

	:global([data-component="tabs-trigger"][data-state="active"]) {
		color: var(--ink);
	}

	:global([data-component="tabs-trigger"][data-state="active"]::after) {
		background: var(--accent);
	}

	/* Inside the tab: the scrolling list would cut off an outer ring. */
	:global([data-component="tabs-trigger"]:focus-visible) {
		outline-offset: -3px;
	}

	:global([data-component="tabs-trigger"]:disabled) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	:global([data-component="tabs-trigger"] svg) {
		flex: none;
		width: 16px;
		height: 16px;
	}

	:global([data-component="tabs-trigger"][data-icon-only]) {
		width: 40px;
		padding-inline: 0;
	}

	:global([data-component="tabs-trigger"][data-orientation="vertical"]) {
		justify-content: flex-start;
		text-align: start;
		white-space: normal;
	}

	:global([data-component="tabs-trigger"][data-orientation="vertical"]::after) {
		inset: 8px 0 8px auto;
		width: 3px;
		height: auto;
	}

	@media (pointer: coarse) {
		:global([data-component="tabs-trigger"]) {
			min-height: 44px;
		}

		:global([data-component="tabs-trigger"][data-icon-only]) {
			width: 44px;
		}
	}

	@media (forced-colors: active) {
		:global([data-component="tabs-trigger"][data-state="active"]::after) {
			background: Highlight;
		}
	}
</style>
