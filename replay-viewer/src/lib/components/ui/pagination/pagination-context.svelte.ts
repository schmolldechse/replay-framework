import { getContext, setContext } from "svelte";
import type { PaginationOrientation } from "./types.ts";

export interface PaginationContext {
	/** The page shown, 0 without pages. */
	readonly page: number;
	readonly pageCount: number;
	readonly orientation: PaginationOrientation;
	readonly disabled: boolean;
	/** `undefined` when the triggers are buttons. */
	href(page: number): string | undefined;
	/** A click on a trigger. A link is left to the browser. */
	select(page: number, event: MouseEvent): void;
	/** Moves to a page without a trigger, as the playhead does. */
	go(page: number): void;
}

const PAGINATION_CONTEXT_KEY = Symbol("ReplayViewerPagination");

export function setPaginationContext(context: PaginationContext): void {
	setContext(PAGINATION_CONTEXT_KEY, context);
}

export function getPaginationContext(part: string): PaginationContext {
	const context = getContext<PaginationContext | undefined>(PAGINATION_CONTEXT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside PaginationRoot.`);
	return context;
}
