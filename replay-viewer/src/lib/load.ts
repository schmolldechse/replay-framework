// Recognises and checks a dropped file. The viewer trusts no input: a file
// that is not one of the two documents, or one written by a newer server,
// becomes a readable error instead of a broken page.
import { replayReport, sessionDump } from "./documents";
import type { ReplayReport, SessionDump } from "./model";
import { ShapeError, type Shape } from "./shape";

export const SUPPORTED_SCHEMA = 1;

export type Loaded =
  | { kind: "report"; name: string; report: ReplayReport }
  | { kind: "session"; name: string; session: SessionDump };

export class LoadError extends Error {}

type Json = Record<string, unknown>;

const isObject = (value: unknown): value is Json =>
  typeof value === "object" && value !== null && !Array.isArray(value);

/** The densest a timeline may be: more buckets would only exhaust the browser. */
const MAX_BUCKETS = 1_000_000;

function checkSchema(document: Json, what: string) {
  const schema = document.schema;
  if (typeof schema === "number" && schema > SUPPORTED_SCHEMA) {
    throw new LoadError(`This ${what} uses schema ${schema}; this viewer reads up to ${SUPPORTED_SCHEMA}. Update the viewer.`);
  }
}

function conform(document: Json, shape: Shape) {
  try {
    shape(document, "");
  } catch (failure) {
    if (failure instanceof ShapeError) throw new LoadError(failure.message);
    throw failure;
  }
}

/** The timeline gets one row per bucket up to the latest one, so that one is bounded. */
function checkTimeline(report: ReplayReport) {
  if (report.bucketNanos < 1_000_000) throw new LoadError('Field "bucketNanos" is below one millisecond.');
  report.tracks.forEach((track, index) => {
    if (track.density.some((bucket) => bucket.startNanos / report.bucketNanos >= MAX_BUCKETS)) {
      throw new LoadError(`Field "tracks[${index}].density" has a startNanos beyond ${MAX_BUCKETS} buckets.`);
    }
  });
}

export function parse(name: string, text: string): Loaded {
  let document: unknown;
  try {
    document = JSON.parse(text);
  } catch {
    throw new LoadError("The file is not JSON.");
  }
  if (!isObject(document)) throw new LoadError("The file does not contain a JSON object.");

  if ("tracks" in document && "verification" in document) {
    checkSchema(document, "replay report");
    conform(document, replayReport);
    const report = document as unknown as ReplayReport;
    checkTimeline(report);
    return { kind: "report", name, report };
  }

  if ("session" in document && "metrics" in document) {
    checkSchema(document, "session dump");
    conform(document, sessionDump);
    return { kind: "session", name, session: document as unknown as SessionDump };
  }

  throw new LoadError("This is neither a replay report nor a session dump.");
}

export async function readFile(file: File): Promise<Loaded> {
  if (file.size > 256 * 1024 * 1024) throw new LoadError("The file is larger than 256 MiB.");
  return parse(file.name, await file.text());
}
