<script lang="ts">
	import ChevronUp from "@lucide/svelte/icons/chevron-up";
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

	const select = getSelectContext("SelectScrollUpButton");
	const content = getSelectContentContext("SelectScrollUpButton");

	const scrollKey = createAttachmentKey();
	const scroll = autoScroll(
		-1,
		() => select.listbox,
		(tick) => delay(tick)
	);

	const attributes = $derived({
		...restProps,
		// For the pointer only: the keyboard scrolls with the highlight.
		"aria-hidden": true,
		class: className,
		"data-component": "select-scroll-up",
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
	:global([data-component="select-scroll-up"]),
	:global([data-component="select-scroll-down"]) {
		display: flex;
		height: 24px;
		flex: none;
		align-items: center;
		justify-content: center;
		color: var(--ink-secondary);
		cursor: default;
	}
</style>
