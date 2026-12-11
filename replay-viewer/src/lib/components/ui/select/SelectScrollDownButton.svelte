<script lang="ts">
	import ChevronDown from "@lucide/svelte/icons/chevron-down";
	import { createAttachmentKey } from "svelte/attachments";
	import { getSelectContentContext, getSelectContext } from "./select-context.svelte.ts";
	import { autoScroll } from "./select-scroll-attachment.svelte.ts";
	import type { SelectScrollButtonProps } from "./types.ts";

	let {
		delay = () => 50,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: SelectScrollButtonProps = $props();

	const select = getSelectContext("SelectScrollDownButton");
	const content = getSelectContentContext("SelectScrollDownButton");

	const scrollKey = createAttachmentKey();
	const scroll = autoScroll(
		1,
		() => select.listbox,
		(tick) => delay(tick)
	);

	const attributes = $derived({
		...restProps,
		// For the pointer only: the keyboard scrolls with the highlight.
		"aria-hidden": true,
		class: className,
		"data-component": "select-scroll-down",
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
