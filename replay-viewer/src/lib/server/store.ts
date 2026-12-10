import { isReportId } from "../link";

/**
 * The bytebin store that holds encrypted reports. The browser never talks to
 * it: this server fetches a report and passes the bytes on, so the store needs
 * no CORS setup and its address stays private.
 */

/** Longest report accepted from the store, in bytes. */
export const MAX_REPORT_BYTES = 64 * 1024 * 1024;

/** The store's base address, or `undefined` when none is configured or it is not a plain http(s) address. */
export function storeUrl(value: string | undefined): URL | undefined {
  if (!value) return undefined;
  try {
    const url = new URL(value);
    const plain = (url.protocol === "http:" || url.protocol === "https:") && !url.username && !url.password && !url.search && !url.hash;
    return plain ? url : undefined;
  } catch {
    return undefined;
  }
}

export type Fetched = { ok: true; bytes: Uint8Array<ArrayBuffer> } | { ok: false; status: 404 | 413 | 502; reason: string };

export async function fetchReport(store: URL, id: string, fetcher: typeof fetch = fetch): Promise<Fetched> {
  if (!isReportId(id)) return { ok: false, status: 404, reason: "no such report" };
  const address = new URL(`${store.pathname.replace(/\/$/, "")}/${id}`, store);
  let response: Response;
  try {
    response = await fetcher(address, { signal: AbortSignal.timeout(10_000), headers: { Accept: "*/*" } });
  } catch {
    return { ok: false, status: 502, reason: "the store did not answer" };
  }
  if (response.status === 404) return { ok: false, status: 404, reason: "no such report" };
  if (!response.ok) return { ok: false, status: 502, reason: "the store refused the request" };
  if (Number(response.headers.get("content-length") ?? 0) > MAX_REPORT_BYTES) return { ok: false, status: 413, reason: "the report is too large" };
  const bytes = new Uint8Array(await response.arrayBuffer());
  if (bytes.byteLength > MAX_REPORT_BYTES) return { ok: false, status: 413, reason: "the report is too large" };
  return { ok: true, bytes };
}
