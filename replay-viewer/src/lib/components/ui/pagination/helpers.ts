import type { PaginationItem, PaginationOrientation, PaginationRange } from "./types.ts";

function checkInteger(value: number, minimum: number, name: string): void {
	if (!Number.isInteger(value) || value < minimum) {
		throw new Error(`Pagination: \`${name}\` must be an integer of at least ${minimum}, not ${value}.`);
	}
}

export function pageCountOf(count: number, perPage: number): number {
	checkInteger(count, 0, "count");
	checkInteger(perPage, 1, "perPage");
	return Math.ceil(count / perPage);
}

/** The nearest page there is; 0 without pages. */
export function clampPage(page: number, pageCount: number): number {
	if (pageCount === 0) return 0;
	return Math.min(Math.max(Number.isFinite(page) ? Math.trunc(page) : 1, 1), pageCount);
}

const span = (from: number, to: number) => Array.from({ length: Math.max(to - from + 1, 0) }, (_, index) => from + index);

/**
 * The pages and gaps to show. There are always as many of them, so that the
 * button for the next page does not move away while paging.
 */
export function paginationItems(
	pageCount: number,
	page: number,
	siblingCount: number,
	boundaryCount: number
): PaginationItem[] {
	checkInteger(siblingCount, 0, "siblingCount");
	checkInteger(boundaryCount, 0, "boundaryCount");

	const asPages = (values: number[]): PaginationItem[] =>
		values.map((value) => ({ type: "page", value, key: `page-${value}` }));
	const start: PaginationItem = { type: "ellipsis", key: "ellipsis-start" };
	const end: PaginationItem = { type: "ellipsis", key: "ellipsis-end" };

	if (pageCount <= 2 * boundaryCount + 2 * siblingCount + 3) return asPages(span(1, pageCount));

	const current = clampPage(page, pageCount);
	const atEnd = boundaryCount + 2 * siblingCount + 2;
	const first = asPages(span(1, boundaryCount));
	const last = asPages(span(pageCount - boundaryCount + 1, pageCount));

	if (current <= boundaryCount + siblingCount + 2) return [...asPages(span(1, atEnd)), end, ...last];
	if (current >= pageCount - boundaryCount - siblingCount - 1) {
		return [...first, start, ...asPages(span(pageCount - atEnd + 1, pageCount))];
	}
	return [...first, start, ...asPages(span(current - siblingCount, current + siblingCount)), end, ...last];
}

export function rangeOf(count: number, perPage: number, page: number): PaginationRange {
	if (page === 0) return { start: 0, end: 0 };
	return { start: (page - 1) * perPage + 1, end: Math.min(page * perPage, count) };
}

/** Where an arrow, Home or End moves among `length` triggers; `null` for other keys. */
export function triggerTarget(
	key: string,
	index: number,
	length: number,
	orientation: PaginationOrientation,
	loop: boolean
): number | null {
	if (key === "Home") return 0;
	if (key === "End") return length - 1;

	const [back, forward] = orientation === "horizontal" ? ["ArrowLeft", "ArrowRight"] : ["ArrowUp", "ArrowDown"];
	if (key !== back && key !== forward) return null;

	const next = index + (key === forward ? 1 : -1);
	if (loop) return (next + length) % length;
	return Math.min(Math.max(next, 0), length - 1);
}

/** The page a key moves the playhead to; `null` for other keys. */
export function playheadTarget(key: string, page: number, pageCount: number): number | null {
	const jump = Math.max(Math.round(pageCount / 10), 1);
	const targets: Record<string, number> = {
		ArrowLeft: page - 1,
		ArrowUp: page - 1,
		ArrowRight: page + 1,
		ArrowDown: page + 1,
		PageUp: page - jump,
		PageDown: page + jump,
		Home: 1,
		End: pageCount
	};
	const target = targets[key];
	return target === undefined ? null : clampPage(target, pageCount);
}

/** The page at a share of the track's length. */
export function pageAt(share: number, pageCount: number): number {
	return clampPage(1 + Math.round(Math.min(Math.max(share, 0), 1) * (pageCount - 1)), pageCount);
}

/** The smallest block of an edge, so that it stays visible with many pages. */
const MINIMUM_BLOCK = 3;

/** Where the colored part of the track starts and how long it is, in percent. */
export function trackFill(
	page: number,
	pageCount: number,
	kind: "playhead" | "progress" | "block"
): { start: number; size: number; at: number } {
	if (pageCount === 0) return { start: 0, size: 0, at: 0 };

	const at = pageCount === 1 ? 0 : ((page - 1) / (pageCount - 1)) * 100;
	if (kind === "playhead") return { start: 0, size: at, at };
	if (kind === "progress") return { start: 0, size: (page / pageCount) * 100, at };

	const size = Math.max(100 / pageCount, MINIMUM_BLOCK);
	return { start: (at / 100) * (100 - size), size, at };
}
