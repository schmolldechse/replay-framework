import type { Reroute } from "@sveltejs/kit/hooks";
import { LOCAL_REPORT } from "#lib/link.ts";

/** The files opened in this browser are shown by the pages of a report, under their own address. */
export const reroute: Reroute = ({ url }) => {
	if (url.pathname === "/files") return `/r/${LOCAL_REPORT}`;
	// The overview had an address of its own before.
	const overview = /^(\/r\/[^/]+)\/overview$/.exec(url.pathname);
	if (overview) return overview[1];
};
