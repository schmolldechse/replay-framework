import { isReportId, isSessionId, LOCAL_REPORT } from "#lib/link.ts";
import { defineParams } from "@sveltejs/kit/params";
import { VIEWS } from "#lib/views/navigation.ts";

/** Matchers of the route parameters: an address with another shape is a 404 before any code runs. */
export const params = defineParams({
	report: (value: string) => (value === LOCAL_REPORT || isReportId(value) ? value : undefined),
	session: (value: string) => (isSessionId(value) ? value : undefined),
	// The views that are not rebuilt yet; the overview is the report's own address.
	view: (value: string) => (value !== "overview" && VIEWS.some((view) => view.id === value) ? value : undefined)
});
