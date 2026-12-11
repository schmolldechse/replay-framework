import type { Snippet } from "svelte";
import type { Documents, ViewId } from "../../views/navigation.ts";

export interface ReportFrameProps {
	documents: Documents;
	/** The id of the stored report, or `LOCAL_REPORT` for the opened files. */
	id: string;
	/** Kept on every link, such as the fragment with a report's key. */
	suffix?: string;
	current?: ViewId;
	children?: Snippet;
}
