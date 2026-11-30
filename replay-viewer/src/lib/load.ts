// Recognises and checks a dropped file. The viewer trusts no input: a file
// that is not one of the two documents, or one written by a newer server,
// becomes a readable error instead of a broken page.
import type { ReplayReport, SessionDump } from "./model";

export const SUPPORTED_SCHEMA = 1;

export type Loaded =
  | { kind: "report"; name: string; report: ReplayReport }
  | { kind: "session"; name: string; session: SessionDump };

export class LoadError extends Error {}

type Json = Record<string, unknown>;

const isObject = (value: unknown): value is Json =>
  typeof value === "object" && value !== null && !Array.isArray(value);

function require(document: Json, path: string, type: "object" | "array" | "number" | "string" | "boolean") {
  let value: unknown = document;
  for (const key of path.split(".")) {
    value = isObject(value) ? value[key] : undefined;
  }
  const ok = type === "array" ? Array.isArray(value) : type === "object" ? isObject(value) : typeof value === type;
  if (!ok) throw new LoadError(`Field "${path}" is missing or not ${type === "array" ? "a list" : `a ${type}`}.`);
}

function checkSchema(document: Json, what: string) {
  require(document, "schema", "number");
  const schema = document.schema as number;
  if (schema > SUPPORTED_SCHEMA) {
    throw new LoadError(`This ${what} uses schema ${schema}; this viewer reads up to ${SUPPORTED_SCHEMA}. Update the viewer.`);
  }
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
    for (const [path, type] of [
      ["replay.replayId", "string"], ["replay.durationNanos", "number"], ["replay.storedBytes", "number"],
      ["requirements", "object"], ["bucketNanos", "number"], ["tracks", "array"],
      ["verification.findings", "array"],
    ] as const) require(document, path, type);
    (document.tracks as unknown[]).forEach((track, index) => {
      if (!isObject(track)) throw new LoadError(`Track ${index} is not an object.`);
      for (const [path, type] of [
        ["kind", "string"], ["frames", "number"], ["segments", "array"], ["packets", "array"], ["density", "array"],
      ] as const) require(track, path, type);
    });
    return { kind: "report", name, report: document as unknown as ReplayReport };
  }

  if ("session" in document && "metrics" in document) {
    checkSchema(document, "session dump");
    for (const [path, type] of [
      ["replay", "string"], ["snapshot.duration", "number"], ["metrics.buffering", "object"],
      ["metrics.segments", "object"], ["metrics.buffer", "object"], ["metrics.scheduler", "object"],
    ] as const) require(document, path, type);
    return { kind: "session", name, session: document as unknown as SessionDump };
  }

  throw new LoadError("This is neither a replay report nor a session dump.");
}

export async function readFile(file: File): Promise<Loaded> {
  if (file.size > 256 * 1024 * 1024) throw new LoadError("The file is larger than 256 MiB.");
  return parse(file.name, await file.text());
}
