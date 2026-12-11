<script lang="ts">
	import ChevronDown from "@lucide/svelte/icons/chevron-down";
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

	const combobox = getComboboxContext("ComboboxScrollDownButton");
	const content = getComboboxContentContext("ComboboxScrollDownButton");

	const scrollKey = createAttachmentKey();
	const scroll = autoScroll(
		1,
		() => combobox.listbox,
		(tick) => delay(tick)
	);

	const attributes = $derived({
		...restProps,
		// For the pointer only: the keyboard scrolls with the highlight.
		"aria-hidden": true,
		class: className,
		"data-component": "combobox-scroll-down",
		[scrollKey]: scroll
	});
</script>

{#if content.canScrollDown}
	{#if child}
		{@render child({ props: attributes })}
	{:else}
		<div bind:this={ref} {...attributes}>
			{#if children}{@render children()}{:else}<ChevronDown size={16} />{/if}
		</div>
	{/if}
{/if}
