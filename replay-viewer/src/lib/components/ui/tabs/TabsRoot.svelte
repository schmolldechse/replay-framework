<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { compositionProblems, idSegment, selectedTab } from "./helpers.ts";
	import { watchComposition } from "./tabs-attachment.svelte.ts";
	import { setTabsContext } from "./tabs-context.svelte.ts";
	import type { TabsEntry, TabsRootProps } from "./types.ts";

	const uid = $props.id();

	let {
		value = $bindable(),
		onValueChange,
		orientation = "horizontal",
		activationMode = "automatic",
		loop = true,
		disabled = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: TabsRootProps = $props();

	let tabs = $state.raw<TabsEntry[]>([]);
	let first = $state.raw<string>();

	setTabsContext({
		get orientation() {
			return orientation;
		},
		get activationMode() {
			return activationMode;
		},
		get loop() {
			return loop;
		},
		get disabled() {
			return disabled;
		},
		// Not a `$derived`: the server would keep what it computed before the
		// first tab announced itself.
		get selected() {
			// Until the document can be read, the first announced tab stands in.
			return tabs.length > 0 ? selectedTab(tabs, value) : (value ?? first);
		},
		announce(tab, tabDisabled) {
			if (first === undefined && !tabDisabled) first = tab;
		},
		report(next) {
			tabs = next;
		},
		select(next) {
			if (next === value) return;
			value = next;
			onValueChange?.(next);
		},
		triggerId: (tab) => `${uid}-tab-${idSegment(tab)}`,
		panelId: (tab) => `${uid}-panel-${idSegment(tab)}`
	});

	// A plain Set: nothing renders from it, it only keeps a warning from repeating.
	const warned = new Set<string>();
	const watchKey = createAttachmentKey();
	const watch = watchComposition((found, panels) => {
		for (const problem of compositionProblems(found, panels, value)) {
			if (!warned.has(problem)) console.warn(problem);
			warned.add(problem);
		}
	});

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "tabs",
		"data-orientation": orientation,
		"data-disabled": disabled ? "" : undefined,
		[watchKey]: import.meta.env.DEV ? watch : undefined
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
	:global([data-component="tabs"]) {
		min-width: 0;
	}

	:global([data-component="tabs"][data-orientation="vertical"]) {
		display: flex;
		align-items: stretch;
	}
</style>
