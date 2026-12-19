import { isReportId, isSessionId, LOCAL_REPORT } from "#lib/link.ts";
import { defineParams } from "@sveltejs/kit/params";

/** Matchers of the route parameters: an address with another shape is a 404 before any code runs. */
export const params = defineParams({
	report: (value: string) => (value === LOCAL_REPORT || isReportId(value) ? value : undefined),
	session: (value: string) => (isSessionId(value) ? value : undefined)
});
