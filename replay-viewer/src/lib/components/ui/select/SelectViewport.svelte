<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { getSelectContentContext, getSelectContext } from "./select-context.svelte.ts";
	import type { SelectViewportProps } from "./types.ts";

	let {
		class: className,
		children,
		child,
		ref = $bindable(null),
		onkeydown,
		onscroll,
		...restProps
	}: SelectViewportProps = $props();

	const select = getSelectContext("SelectViewport");
	const content = getSelectContentContext("SelectViewport");

	function measure(element: HTMLElement) {
		const up = element.scrollTop > 1;
		const down = element.scrollTop + element.clientHeight < element.scrollHeight - 1;
		if (up !== content.canScrollUp || down !== content.canScrollDown) content.setScroll(up, down);
	}

	const register: Attachment<HTMLElement> = (element) => {
		select.setListbox(element);
		const observer = new ResizeObserver(() => measure(element));
		observer.observe(element);
		const mutations = new MutationObserver(() => measure(element));
		mutations.observe(element, { childList: true, subtree: true });
		return () => {
			observer.disconnect();
			mutations.disconnect();
			select.setListbox(undefined);
		};
	};
	const registerKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLDivElement };

	const attributes = $derived({
		...restProps,
		id: select.listboxId,
		role: "listbox" as const,
		tabindex: -1,
		class: className,
		"aria-labelledby": restProps["aria-label"] ? undefined : (restProps["aria-labelledby"] ?? select.triggerId),
		"aria-multiselectable": select.type === "multiple" || undefined,
		"aria-activedescendant": select.open ? select.highlighted : undefined,
		"data-component": "select-viewport",
		onkeydown(event: Handled<KeyboardEvent>) {
			onkeydown?.(event);
			select.keydown(event);
		},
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
	:global([data-component="select-viewport"]) {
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
		[data-component="select-content"]:has([data-component="select-scroll-up"], [data-component="select-scroll-down"])
			[data-component="select-viewport"]
	) {
		scrollbar-width: none;
	}
</style>
