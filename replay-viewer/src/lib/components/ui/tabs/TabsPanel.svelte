<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { watchLeadingControl } from "./tabs-attachment.svelte.ts";
	import { getTabsContext } from "./tabs-context.svelte.ts";
	import type { TabsPanelProps } from "./types.ts";

	let {
		value,
		forceMount = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		tabindex,
		...restProps
	}: TabsPanelProps = $props();

	const tabs = getTabsContext("TabsPanel");
	const selected = $derived(tabs.selected === value);

	let startsWithControl = $state(false);
	const watchKey = createAttachmentKey();
	const watch = watchLeadingControl((focusable) => (startsWithControl = focusable));

	// The element is always there, so that a tab's `aria-controls` has a target.
	const attributes = $derived({
		...restProps,
		id: tabs.panelId(value),
		role: "tabpanel" as const,
		class: className,
		hidden: !selected,
		tabindex: tabindex ?? (startsWithControl ? undefined : 0),
		"aria-labelledby": tabs.triggerId(value),
		"data-component": "tabs-panel",
		"data-value": value,
		"data-state": selected ? "active" : "inactive",
		"data-orientation": tabs.orientation,
		[watchKey]: watch
	});
</script>

{#if child}
	{@render child({ selected, props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{#if selected || forceMount}
			{@render children?.({ selected })}
		{/if}
	</div>
{/if}

<style>
	:global([data-component="tabs-panel"]) {
		min-width: 0;
		padding: 14px;
	}

	:global([data-component="tabs-panel"][data-orientation="vertical"]) {
		flex: 1;
		padding-block: 6px;
	}
</style>
