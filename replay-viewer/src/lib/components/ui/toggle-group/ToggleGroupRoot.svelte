<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { isPressed, tabStop, targetIndex, toggled, type ToggleGroupValue } from "./helpers.ts";
	import { itemAt, itemsOf, watchItems } from "./toggle-group-attachment.svelte.ts";
	import { setToggleGroupContext } from "./toggle-group-context.svelte.ts";
	import type { ToggleGroupEntry, ToggleGroupRootProps } from "./types.ts";

	let {
		type,
		value = $bindable(),
		onValueChange,
		selectionRequired = false,
		disabled = false,
		orientation = "horizontal",
		loop = true,
		rovingFocus = true,
		semanticRole = "group",
		size = "default",
		class: className,
		children,
		child,
		ref = $bindable(null),
		onkeydown,
		onfocusin,
		...restProps
	}: ToggleGroupRootProps = $props();

	let items = $state.raw<ToggleGroupEntry[]>([]);
	let focused = $state<string>();

	const stop = $derived(tabStop(items, focused, value));

	setToggleGroupContext({
		get disabled() {
			return disabled;
		},
		get orientation() {
			return orientation;
		},
		isPressed: (item) => isPressed(value, item),
		tabIndex(item) {
			// Before the items are known, on the server too, all stay reachable.
			if (!rovingFocus || stop === undefined) return undefined;
			return item === stop ? 0 : -1;
		},
		toggle(item) {
			const order = items.map((entry) => entry.value);
			const next = toggled(type, value as ToggleGroupValue, item, selectionRequired, order);
			if (!next) return;
			value = next.value;
			(onValueChange as ((value: ToggleGroupValue) => void) | undefined)?.(next.value);
		}
	});

	function keydown(event: KeyboardEvent & { currentTarget: HTMLDivElement }) {
		onkeydown?.(event);
		if (event.defaultPrevented || !rovingFocus || event.altKey || event.ctrlKey || event.metaKey) return;

		const group = event.currentTarget;
		const from = itemAt(group, event.target);
		if (!from) return;
		const enabled = itemsOf(group).filter((item) => !item.disabled);
		const rightToLeft = getComputedStyle(group).direction === "rtl";
		const index = targetIndex(event.key, orientation, rightToLeft, enabled.indexOf(from), enabled.length, loop);
		if (index === null) return;
		event.preventDefault();
		enabled[index]?.focus();
	}

	function focusin(event: FocusEvent & { currentTarget: HTMLDivElement }) {
		onfocusin?.(event);
		focused = itemAt(event.currentTarget, event.target)?.dataset.value ?? focused;
	}

	const watchKey = createAttachmentKey();
	const watch = watchItems((next) => (items = next));

	const attributes = $derived({
		...restProps,
		role: semanticRole,
		class: className,
		"aria-orientation": semanticRole === "toolbar" && orientation === "vertical" ? orientation : undefined,
		"data-component": "toggle-group",
		"data-type": type,
		"data-orientation": orientation,
		"data-size": size,
		"data-disabled": disabled ? "" : undefined,
		onkeydown: keydown,
		onfocusin: focusin,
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
	:global([data-component="toggle-group"]) {
		display: inline-flex;
		max-width: 100%;
		align-items: stretch;
	}

	/* Keys that do not fit move to the next line: words are never split. */
	:global([data-component="toggle-group"][data-orientation="horizontal"]) {
		flex-wrap: wrap;
		row-gap: 4px;
		/* Takes up the 1px by which every key overlaps the one before it. */
		padding-inline-start: 1px;
	}

	:global([data-component="toggle-group"][data-orientation="vertical"]) {
		flex-direction: column;
	}
</style>
