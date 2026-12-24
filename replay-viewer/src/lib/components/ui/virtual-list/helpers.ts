// The arithmetic of a virtualized list. It knows no DOM.

export interface Layout {
	/** Where each item starts, from the start of the items. */
	starts: number[];
	sizes: number[];
	/** The size of the whole list, padding included. */
	total: number;
}

/** Places `count` items one after another. */
export function layout(count: number, sizeOf: (index: number) => number, gap = 0, paddingStart = 0, paddingEnd = 0): Layout {
	const starts: number[] = new Array(count);
	const sizes: number[] = new Array(count);
	let at = paddingStart;
	for (let index = 0; index < count; index++) {
		const size = Math.max(0, sizeOf(index));
		starts[index] = at;
		sizes[index] = size;
		at += size + (index < count - 1 ? gap : 0);
	}
	return { starts, sizes, total: at + paddingEnd };
}

/** The index of the first item that ends after `offset`, or `count - 1` past the end. */
export function indexAt(placed: Layout, offset: number): number {
	let low = 0;
	let high = placed.starts.length - 1;
	if (high < 0) return -1;
	while (low < high) {
		const middle = (low + high) >> 1;
		if (placed.starts[middle]! + placed.sizes[middle]! <= offset) low = middle + 1;
		else high = middle;
	}
	return low;
}

/** The first and the last index in view, `[-1, -1]` for no items. */
export function visibleRange(placed: Layout, offset: number, viewport: number): [number, number] {
	if (placed.starts.length === 0) return [-1, -1];
	const first = indexAt(placed, Math.max(0, offset));
	let last = first;
	while (last < placed.starts.length - 1 && placed.starts[last + 1]! < offset + viewport) last++;
	return [first, last];
}

/** The indexes of the view and the overscan around them. */
export function defaultRange({
	first,
	last,
	overscan,
	count
}: {
	first: number;
	last: number;
	overscan: number;
	count: number;
}): number[] {
	if (first < 0) return [];
	const from = Math.max(0, first - overscan);
	const to = Math.min(count - 1, last + overscan);
	return Array.from({ length: to - from + 1 }, (_, step) => from + step);
}

/** The scroll position that brings an item into view. `current` is where the list is scrolled now. */
export function offsetFor(
	placed: Layout,
	index: number,
	viewport: number,
	current: number,
	align: "start" | "center" | "end" | "auto" = "auto"
): number {
	const start = placed.starts[index];
	const size = placed.sizes[index];
	if (start === undefined || size === undefined) return current;
	const end = start + size;
	const top =
		align === "start"
			? start
			: align === "end"
				? end - viewport
				: align === "center"
					? start + size / 2 - viewport / 2
					: undefined;
	const wanted = top ?? (start < current ? start : end > current + viewport ? end - viewport : current);
	return Math.max(0, Math.min(wanted, Math.max(0, placed.total - viewport)));
}

/** Whether the last items are within `threshold` items of the visible part. */
export const nearEnd = (last: number, count: number, threshold: number): boolean => count > 0 && last >= count - 1 - threshold;
