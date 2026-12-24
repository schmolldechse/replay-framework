<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { targetIndex } from "./helpers.ts";
	import { triggerAt, triggersOf, watchTriggers } from "./tabs-attachment.svelte.ts";
	import { getTabsContext, setTabsListContext } from "./tabs-context.svelte.ts";
	import type { TabsListProps } from "./types.ts";

	let {
		class: className,
		children,
		child,
		ref = $bindable(null),
		onkeydown,
		onfocusin,
		onfocusout,
		...restProps
	}: TabsListProps = $props();

	const tabs = getTabsContext("TabsList");

	// With manual activation, Tab returns to the focused trigger while the focus
	// is in the list, and to the selected one afterwards.
	let focused = $state<string>();

	setTabsListContext({
		tabIndex(value) {
			const stop = focused ?? tabs.selected;
			if (stop === undefined) return undefined;
			return value === stop ? 0 : -1;
		}
	});

	function keydown(event: KeyboardEvent & { currentTarget: HTMLDivElement }) {
		onkeydown?.(event);
		if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return;

		const list = event.currentTarget;
		const from = triggerAt(list, event.target);
		if (!from) return;
		const enabled = triggersOf(list).filter((trigger) => !trigger.disabled);
		const rightToLeft = getComputedStyle(list).direction === "rtl";
		const index = targetIndex(event.key, tabs.orientation, rightToLeft, enabled.indexOf(from), enabled.length, tabs.loop);
		if (index === null) return;
		event.preventDefault();
		enabled[index]?.focus();
	}

	function focusin(event: FocusEvent & { currentTarget: HTMLDivElement }) {
		onfocusin?.(event);
		const value = triggerAt(event.currentTarget, event.target)?.dataset.value;
		if (value === undefined) return;
		focused = value;
		if (tabs.activationMode === "automatic" && value !== tabs.selected) tabs.select(value);
	}

	function focusout(event: FocusEvent & { currentTarget: HTMLDivElement }) {
		onfocusout?.(event);
		if (!event.currentTarget.contains(event.relatedTarget as Node | null)) focused = undefined;
	}

	const watchKey = createAttachmentKey();
	const watch = watchTriggers((found) => tabs.report(found));

	const attributes = $derived({
		...restProps,
		role: "tablist" as const,
		class: className,
		"aria-orientation": tabs.orientation === "vertical" ? tabs.orientation : undefined,
		"data-component": "tabs-list",
		"data-orientation": tabs.orientation,
		onkeydown: keydown,
		onfocusin: focusin,
		onfocusout: focusout,
		[watchKey]: watch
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
	/* The line the tabs stand on. */
	:global([data-component="tabs-list"]) {
		display: flex;
		min-width: 0;
		box-shadow: inset 0 -1px 0 var(--line);
	}

	/* Tabs that do not fit are scrolled to. */
	:global([data-component="tabs-list"][data-orientation="horizontal"]) {
		overflow-x: auto;
		overflow-y: hidden;
		scrollbar-width: thin;
	}

	:global([data-component="tabs-list"][data-orientation="vertical"]) {
		flex: none;
		flex-direction: column;
		box-shadow: inset -1px 0 0 var(--line);
	}
</style>
