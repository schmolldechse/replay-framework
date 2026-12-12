<script lang="ts">
	import { untrack } from "svelte";
	import type { Attachment } from "svelte/attachments";
	import { defaultRange, layout, nearEnd, offsetFor, visibleRange } from "./helpers.ts";
	import type { ScrollOptions, VirtualItem, VirtualListProps } from "./types.ts";

	let {
		label,
		count,
		estimateSize,
		overscan = 4,
		gap = 0,
		paddingStart = 0,
		paddingEnd = 0,
		horizontal = false,
		getItemKey,
		measure: measured = true,
		initialOffset = 0,
		rangeExtractor,
		onChange,
		onEndReached,
		endThreshold = 6,
		role = "region",
		listRole = "list",
		itemRole = "listitem",
		item,
		header,
		footer,
		class: className,
		ref = $bindable(null),
		...restProps
	}: VirtualListProps = $props();

	let offset = $state(untrack(() => initialOffset));
	let viewport = $state(0);
	/** How much of the scrolling area lies before the first item: the header. */
	let before = $state(0);
	let scrolling = $state(false);
	let inner = $state<HTMLDivElement>();

	// A measured size is kept for the key of its item. The version tells the layout to read it anew,
	// so the map itself is not reactive (the Map suggestion of the autofixer does not apply).
	const sizes = new Map<string | number, number>();
	let version = $state(0);

	const keyOf = (index: number) => getItemKey?.(index) ?? index;
	const estimate = (index: number) => (typeof estimateSize === "function" ? estimateSize(index) : estimateSize);

	const placed = $derived.by(() => {
		void version;
		return layout(count, (index) => sizes.get(keyOf(index)) ?? estimate(index), gap, paddingStart, paddingEnd);
	});
	// The header lies over the start of the view, so the items see a smaller one.
	const room = $derived(Math.max(0, viewport - before));
	const view = $derived(visibleRange(placed, offset, room));
	const indexes = $derived(
		(rangeExtractor ?? defaultRange)({ first: view[0], last: view[1], overscan, count }).filter(
			(index) => index >= 0 && index < count
		)
	);
	const items = $derived<VirtualItem[]>(
		indexes.map((index) => ({
			index,
			key: keyOf(index),
			start: placed.starts[index]!,
			size: placed.sizes[index]!,
			end: placed.starts[index]! + placed.sizes[index]!
		}))
	);

	const axis = $derived(
		horizontal
			? ({ client: "clientWidth", scroll: "scrollLeft", to: "left", inner: "offsetLeft", move: "translateX" } as const)
			: ({ client: "clientHeight", scroll: "scrollTop", to: "top", inner: "offsetTop", move: "translateY" } as const)
	);

	function read(element: HTMLElement) {
		offset = element[axis.scroll];
		viewport = element[axis.client];
		const items = element.querySelector<HTMLElement>(':scope > [data-part="items"]');
		before = items ? items[axis.inner] : 0;
	}

	/** Reads the scroll position and the size, and follows both. */
	const follow: Attachment<HTMLDivElement> = (element) => {
		let idle: ReturnType<typeof setTimeout> | undefined;
		const scrolled = () => {
			read(element);
			scrolling = true;
			clearTimeout(idle);
			idle = setTimeout(() => (scrolling = false), 150);
		};
		const resized = new ResizeObserver(() => read(element));
		resized.observe(element);
		// The header changes what lies before the items.
		const head = element.querySelector(':scope > [data-part="header"]');
		if (head) resized.observe(head);
		element.addEventListener("scroll", scrolled, { passive: true });
		if (initialOffset) element.scrollTo({ [axis.to]: initialOffset } as ScrollToOptions);
		read(element);
		return () => {
			clearTimeout(idle);
			resized.disconnect();
			element.removeEventListener("scroll", scrolled);
		};
	};

	/** Measures an item and keeps what it finds for its key. */
	const measureItem =
		(key: string | number): Attachment<HTMLDivElement> =>
		(element) => {
			if (!measured) return;
			const observer = new ResizeObserver(() => {
				const box = element.getBoundingClientRect();
				const size = horizontal ? box.width : box.height;
				if (size > 0 && Math.abs((sizes.get(key) ?? -1) - size) > 0.5) {
					sizes.set(key, size);
					version++;
				}
			});
			observer.observe(element);
			return () => observer.disconnect();
		};

	let reachedFor = -1;
	/** Tells what the window is doing, and when the end is near. */
	const report: Attachment<HTMLDivElement> = () => {
		const near = nearEnd(view[1], count, endThreshold);
		const state = { first: view[0], last: view[1], offset, viewport, scrolling, total: placed.total };
		untrack(() => {
			onChange?.(state);
			if (near && reachedFor !== count) {
				reachedFor = count;
				onEndReached?.();
			}
		});
	};

	// Focusable, so that the arrow keys can scroll it.
	const attributes = $derived({
		...restProps,
		class: ["virtual-list", className],
		"data-component": "virtual-list",
		"data-orientation": horizontal ? "horizontal" : "vertical",
		"data-scrolling": scrolling ? "" : undefined,
		role,
		tabindex: 0,
		"aria-label": label
	});

	export function scrollToIndex(index: number, { align = "auto", behavior }: ScrollOptions = {}) {
		if (!ref) return;
		ref.scrollTo({ [axis.to]: offsetFor(placed, index, room, offset, align), behavior } as ScrollToOptions);
	}

	export function scrollToOffset(to: number, { behavior }: Pick<ScrollOptions, "behavior"> = {}) {
		ref?.scrollTo({ [axis.to]: to, behavior } as ScrollToOptions);
	}

	/** Forgets the measured sizes; they are measured again as the items are rendered. */
	export function measure() {
		sizes.clear();
		version++;
	}

	/** The element of an item, when it is rendered. */
	export function itemElement(index: number): HTMLElement | null {
		return inner?.querySelector<HTMLElement>(`:scope > [data-index="${index}"]`) ?? null;
	}
</script>

<div {...attributes} bind:this={ref} {@attach follow} {@attach report}>
	{#if header}<div data-part="header">{@render header()}</div>{/if}
	<div
		bind:this={inner}
		data-part="items"
		role={listRole}
		style:width={horizontal ? `${placed.total}px` : undefined}
		style:height={horizontal ? undefined : `${placed.total}px`}
	>
		{#each items as entry (entry.key)}
			<div
				{@attach measureItem(entry.key)}
				data-part="item"
				data-index={entry.index}
				role={itemRole === "none" ? "none" : itemRole}
				aria-setsize={itemRole === "none" ? undefined : count}
				aria-posinset={itemRole === "none" ? undefined : entry.index + 1}
				style:transform="{axis.move}({entry.start}px)"
				style:height={!horizontal && !measured ? `${entry.size}px` : undefined}
				style:width={horizontal && !measured ? `${entry.size}px` : undefined}
			>
				{@render item(entry)}
			</div>
		{/each}
	</div>
	{#if footer}<div data-part="footer">{@render footer()}</div>{/if}
</div>

<style>
	:global([data-component="virtual-list"]) {
		position: relative;
		overflow: auto;
		min-height: 0;
		overscroll-behavior: contain;
	}

	:global([data-component="virtual-list"][data-orientation="horizontal"]) {
		display: flex;
	}

	:global([data-component="virtual-list"] > [data-part="header"]) {
		position: sticky;
		z-index: 1;
		inset-block-start: 0;
		background: var(--surface-page);
	}

	:global([data-component="virtual-list"][data-orientation="horizontal"] > [data-part="header"]) {
		inset-block-start: auto;
		inset-inline-start: 0;
	}

	:global([data-component="virtual-list"] > [data-part="items"]) {
		position: relative;
	}

	:global([data-component="virtual-list"][data-orientation="horizontal"] > [data-part="items"]) {
		flex: none;
	}

	:global([data-component="virtual-list"] > [data-part="items"] > [data-part="item"]) {
		position: absolute;
		inset-block-start: 0;
		inset-inline-start: 0;
		inset-inline-end: 0;
	}

	:global([data-component="virtual-list"][data-orientation="horizontal"] > [data-part="items"] > [data-part="item"]) {
		inset-block: 0;
		inset-inline-end: auto;
	}

	:global([data-component="virtual-list"][data-orientation="horizontal"] > [data-part="footer"]) {
		flex: none;
	}
</style>
