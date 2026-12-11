import type { Reroute } from "@sveltejs/kit/hooks";
import { LOCAL_REPORT } from "#lib/link.ts";

/**
 * The files opened in this browser are shown by the pages of a report, under
 * their own address. The views that are not rebuilt yet have their own routes
 * under `/files`.
 */
export const reroute: Reroute = ({ url }) => {
	const local = /^\/files(\/timeline|\/segments|\/packets)?$/.exec(url.pathname);
	if (local) return `/report/${LOCAL_REPORT}${local[1] ?? ""}`;
};
