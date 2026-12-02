// Report links: <viewer>/#/r/<id>?k=<key>. The fragment is never sent to a
// server. The store the report is fetched from is the viewer's own
// configuration, never part of the link, so a link cannot point the viewer
// at another server.
import { EnvelopeError, openEnvelope } from "./envelope";

export interface ReportLink {
  id: string;
  key: string;
}

export interface ViewerConfig {
  /** Address of the bytebin store as the browser reaches it. */
  bytebinUrl?: string;
}

const MAX_DOWNLOAD_BYTES = 64 * 1024 * 1024;

export function parseLink(hash: string): ReportLink | undefined {
  const match = /^#\/r\/([A-Za-z0-9_-]{1,64})\?k=([A-Za-z0-9_-]{43})$/.exec(hash);
  return match ? { id: match[1]!, key: match[2]! } : undefined;
}

export function reportUrl(config: ViewerConfig, id: string): string {
  const base = config.bytebinUrl;
  if (!base || !/^https?:\/\//.test(base)) {
    throw new EnvelopeError("This viewer has no report store configured (bytebinUrl in viewer-config.json).");
  }
  return `${base.replace(/\/+$/, "")}/${id}`;
}

async function readConfig(fetcher: typeof fetch): Promise<ViewerConfig> {
  try {
    const response = await fetcher("./viewer-config.json", { cache: "no-store" });
    return response.ok ? ((await response.json()) as ViewerConfig) : {};
  } catch {
    return {};
  }
}

/** Fetches a linked report from the configured store and decrypts it. */
export async function fetchReport(link: ReportLink, fetcher: typeof fetch = fetch): Promise<string> {
  const url = reportUrl(await readConfig(fetcher), link.id);
  let response: Response;
  try {
    response = await fetcher(url, { credentials: "omit", referrerPolicy: "no-referrer" });
  } catch {
    throw new EnvelopeError("The report store cannot be reached.");
  }
  if (!response.ok) {
    throw new EnvelopeError(response.status === 404
      ? "The store has no such report. It may have expired."
      : `The report store answered with status ${response.status}.`);
  }
  const bytes = new Uint8Array(await response.arrayBuffer());
  if (bytes.length > MAX_DOWNLOAD_BYTES) throw new EnvelopeError("The report is too large.");
  return openEnvelope(bytes, link.key);
}
