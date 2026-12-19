import { LOCAL_REPORT } from "../../link.ts";
import type { ViewId } from "../../views/navigation.ts";

export const plural = (count: number, word: string) => `${count} ${word}${count === 1 ? "" : "s"}`;

/**
 * The address of a view. The overview is the report's own address; the opened
 * files have theirs. `suffix` is the fragment with the key of a linked report.
 */
export function viewHref(view: ViewId, id: string, suffix: string): string {
	const base = id === LOCAL_REPORT ? "/files" : `/report/${id}`;
	return `${base}${view === "overview" ? "" : `/${view}`}${suffix}`;
}
