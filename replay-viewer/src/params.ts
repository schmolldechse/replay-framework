import { isReportId, isSessionId } from "#lib/link.ts";
import { defineParams } from "@sveltejs/kit/params";
import { VIEWS } from "#lib/views/navigation.ts";

/** Matchers of the route parameters: an address with another shape is a 404 before any code runs. */
export const params = defineParams({
  report: (value: string) => (isReportId(value) ? value : undefined),
  session: (value: string) => (isSessionId(value) ? value : undefined),
  view: (value: string) => (VIEWS.some((view) => view.id === value) ? value : undefined),
});
