<script lang="ts">
	import ChevronUp from "@lucide/svelte/icons/chevron-up";
	import { createAttachmentKey } from "svelte/attachments";
	import { getComboboxContentContext, getComboboxContext } from "./combobox-context.svelte.ts";
	import { autoScroll } from "./combobox-scroll-attachment.svelte.ts";
	import type { ComboboxScrollButtonProps } from "./types.ts";

	let {
		delay = () => 50,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: ComboboxScrollButtonProps = $props();

	const combobox = getComboboxContext("ComboboxScrollUpButton");
	const content = getComboboxContentContext("ComboboxScrollUpButton");

	const scrollKey = createAttachmentKey();
	const scroll = autoScroll(
		-1,
		() => combobox.listbox,
		(tick) => delay(tick)
	);

	const attributes = $derived({
		...restProps,
		// For the pointer only: the keyboard scrolls with the highlight.
		"aria-hidden": true,
		class: className,
		"data-component": "combobox-scroll-up",
		[scrollKey]: scroll
	});
</script>

{#if content.canScrollUp}
	{#if child}
		{@render child({ props: attributes })}
	{:else}
		<div bind:this={ref} {...attributes}>
			{#if children}{@render children()}{:else}<ChevronUp size={16} />{/if}
		</div>
	{/if}
{/if}

<style>
	:global([data-component="combobox-scroll-up"]),
	:global([data-component="combobox-scroll-down"]) {
		display: flex;
		height: 24px;
		flex: none;
		align-items: center;
		justify-content: center;
		color: var(--ink-secondary);
		cursor: default;
	}
</style>
