<script lang="ts">
	import { createAttachmentKey } from "svelte/attachments";
	import { clampPage, pageCountOf, paginationItems, rangeOf, triggerTarget } from "./helpers.ts";
	import { setPaginationContext } from "./pagination-context.svelte.ts";
	import { measurePagination } from "./pagination-root-attachment.svelte.ts";
	import type { PaginationRootProps } from "./types.ts";

	let {
		count,
		perPage = 1,
		page = $bindable(1),
		onPageChange,
		siblingCount = 1,
		boundaryCount = 1,
		loop = false,
		orientation = "horizontal",
		getHref,
		disabled = false,
		alwaysShow = false,
		label = "Pagination",
		class: className,
		children,
		child,
		ref = $bindable(null),
		onkeydown,
		...restProps
	}: PaginationRootProps = $props();

	const pageCount = $derived(pageCountOf(count, perPage));
	const currentPage = $derived(clampPage(page, pageCount));
	const view = $derived({
		pages: paginationItems(pageCount, currentPage, siblingCount, boundaryCount),
		range: rangeOf(count, perPage, currentPage),
		pageCount,
		currentPage
	});

	let nav: HTMLElement | null = null;

	const reachable = (target: number) => !disabled && target >= 1 && target <= pageCount && target !== currentPage;

	function change(target: number) {
		if (!getHref) page = target;
		onPageChange?.(target);
	}

	setPaginationContext({
		get page() {
			return currentPage;
		},
		get pageCount() {
			return pageCount;
		},
		get orientation() {
			return orientation;
		},
		get disabled() {
			return disabled;
		},
		href: (target) => getHref?.(target),
		select(target, event) {
			if (!reachable(target)) return;
			// A modified click opens the link elsewhere: the page here stays.
			if (getHref && (event.button !== 0 || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey)) return;
			change(target);
		},
		go(target) {
			if (!reachable(target)) return;
			if (!getHref) return change(target);
			if (!nav) return;
			// A real click on a link, so that the router of the application sees it.
			const link = nav.ownerDocument.createElement("a");
			link.href = getHref(target);
			link.hidden = true;
			nav.append(link);
			link.click();
			link.remove();
			onPageChange?.(target);
		}
	});

	function keydown(event: KeyboardEvent & { currentTarget: HTMLElement }) {
		onkeydown?.(event);
		if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return;

		const triggers = [...event.currentTarget.querySelectorAll<HTMLElement>("[data-pagination-trigger]")].filter(
			(trigger) => !trigger.matches(":disabled") && trigger.getClientRects().length > 0
		);
		const index = triggers.indexOf(event.target as HTMLElement);
		if (index === -1) return;

		const next = triggerTarget(event.key, index, triggers.length, orientation, loop);
		if (next === null) return;
		event.preventDefault();
		triggers[next]?.focus();
	}

	const keepRef = (element: HTMLElement) => {
		nav = ref = element;
		return () => {
			nav = ref = null;
		};
	};

	const attributes = $derived({
		...restProps,
		class: className,
		"aria-label": label,
		"data-component": "pagination",
		"data-orientation": orientation,
		"data-disabled": disabled ? "" : undefined,
		onkeydown: keydown,
		[createAttachmentKey()]: keepRef,
		[createAttachmentKey()]: measurePagination
	});
</script>

{#if alwaysShow || pageCount > 1}
	{#if child}
		{@render child({ ...view, props: attributes })}
	{:else}
		<nav {...attributes}>
			{@render children?.(view)}
		</nav>
	{/if}
{/if}

<style>
	/* One column as wide as the pages, so that a track below them matches. */
	:global([data-component="pagination"]) {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, max-content);
		justify-content: center;
		align-items: center;
		row-gap: 6px;
	}

	/* The edge of a table spans the whole width. */
	:global([data-component="pagination"]:has([data-component="pagination-track"][data-variant="edge"])) {
		grid-template-columns: minmax(0, 1fr);
		justify-items: center;
		row-gap: 10px;
	}

	:global([data-component="pagination"][data-orientation="vertical"]) {
		display: inline-grid;
		grid-auto-flow: column;
		grid-template-columns: none;
		align-items: stretch;
		column-gap: 8px;
	}

	:global([data-pagination-trigger]) {
		display: inline-flex;
		min-width: 36px;
		height: 36px;
		align-items: center;
		justify-content: center;
		gap: 6px;
		border: 0;
		border-radius: var(--radius-control);
		background: transparent;
		padding: 0 8px;
		color: var(--ink-secondary);
		font: 600 0.875rem/1 var(--font-sans);
		font-variant-numeric: tabular-nums;
		text-decoration: none;
		white-space: nowrap;
		cursor: pointer;
		user-select: none;
		transition:
			background-color 150ms ease,
			color 150ms ease;
	}

	:global([data-pagination-trigger][data-state="available"]:hover) {
		background: var(--surface-hover);
		color: var(--ink);
	}

	:global([data-pagination-trigger][data-state="current"]) {
		background: var(--surface-selected);
		color: var(--accent-hover);
		cursor: default;
	}

	:global([data-pagination-trigger][data-state="disabled"]) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	:global([data-pagination-trigger] svg) {
		flex: none;
		width: 16px;
		height: 16px;
	}

	@media (pointer: coarse) {
		:global([data-pagination-trigger]) {
			min-width: 44px;
			height: 44px;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-pagination-trigger]) {
			transition: none;
		}
	}

	@media (forced-colors: active) {
		:global([data-pagination-trigger][data-state="current"]) {
			outline: 2px solid Highlight;
			outline-offset: -2px;
		}
	}
</style>
