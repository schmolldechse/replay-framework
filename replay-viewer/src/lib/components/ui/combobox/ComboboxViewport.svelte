<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getComboboxContentContext, getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxViewportProps } from "./types.ts";

	let { class: className, children, child, ref = $bindable(null), onscroll, ...restProps }: ComboboxViewportProps = $props();

	const combobox = getComboboxContext("ComboboxViewport");
	const content = getComboboxContentContext("ComboboxViewport");

	function measure(element: HTMLElement) {
		const up = element.scrollTop > 1;
		const down = element.scrollTop + element.clientHeight < element.scrollHeight - 1;
		if (up !== content.canScrollUp || down !== content.canScrollDown) content.setScroll(up, down);
	}

	const register: Attachment<HTMLElement> = (element) => {
		combobox.setListbox(element);
		const observer = new ResizeObserver(() => measure(element));
		observer.observe(element);
		const mutations = new MutationObserver(() => measure(element));
		mutations.observe(element, { childList: true, subtree: true });
		return () => {
			observer.disconnect();
			mutations.disconnect();
			combobox.setListbox(undefined);
		};
	};
	const registerKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLDivElement };

	const attributes = $derived({
		...restProps,
		id: combobox.listboxId,
		role: "listbox" as const,
		tabindex: -1,
		class: className,
		"aria-labelledby": restProps["aria-label"] ? undefined : (restProps["aria-labelledby"] ?? combobox.labelId),
		"aria-multiselectable": combobox.type === "multiple" || undefined,
		"data-component": "combobox-viewport",
		onscroll(event: Handled<UIEvent>) {
			onscroll?.(event);
			measure(event.currentTarget);
		},
		[registerKey]: register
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
	:global([data-component="combobox-viewport"]) {
		position: relative;
		overflow: hidden auto;
		/* To the edges of the panel, so that a separator can span it. */
		margin-inline: -4px;
		padding-inline: 4px;
		min-height: 0;
		flex: 1 1 auto;
		outline: none;
		overscroll-behavior: contain;
		scrollbar-width: thin;
		scrollbar-color: var(--line-strong) transparent;
	}

	/* The scroll buttons say it already. */
	:global(
		[data-component="combobox-content"]:has([data-component="combobox-scroll-up"], [data-component="combobox-scroll-down"])
			[data-component="combobox-viewport"]
	) {
		scrollbar-width: none;
	}
</style>
