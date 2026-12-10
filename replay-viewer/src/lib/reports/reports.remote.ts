import { BYTEBIN_URL } from "$app/env/private";
import { query } from "$app/server";
import { error } from "@sveltejs/kit";
import { isReportId } from "#lib/link.ts";
import { fetchReport } from "#lib/server/store.ts";

/**
 * A stored report, still encrypted: the key is in the link's fragment and never
 * reaches this server. The browser asks this server, which asks the store, so
 * the store needs no CORS setup and its address stays private.
 */
export const getReport = query("unchecked", async (id: string) => {
  if (!isReportId(id)) error(404, "no such report");
  if (!BYTEBIN_URL) error(404, "no report store is configured");
  const report = await fetchReport(BYTEBIN_URL, id);
  if (!report.ok) error(report.status, report.reason);
  return report.bytes;
});
