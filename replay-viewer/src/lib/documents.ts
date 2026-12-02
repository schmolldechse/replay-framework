// The shapes of the two documents, field by field what the views read. They
// follow the types in model.ts.
import { boolean, either, list, number, object, oneOf, optional, record, string } from "./shape";

const text = either("a string or a number", string, number);
const strings = list(string);

const bucket = object({ startNanos: number, frames: number, payloadBytes: number, ticks: number, peakFramesPerTick: number });

const segment = object({
  ordinal: number, startNanos: number, endNanos: number, frames: number, payloadBytes: number,
  storedBytes: number, ticks: number, peakFramesPerTick: number, decodeMicros: optional(number),
});

const track = object({
  id: number, kind: oneOf("GLOBAL", "WORLD", "STATE", "BLOCK_STATE"), label: string,
  world: optional(string), subjectKind: optional(string),
  checkpoints: number, storedBytes: number, frames: number, payloadBytes: number, ticks: number,
  peakFramesPerTick: number,
  segments: list(segment),
  packets: list(object({ packetId: number, name: string, frames: number, payloadBytes: number })),
  density: list(bucket),
});

const recording = object({
  environment: record(optional(text)),
  limits: record(optional(number)),
  health: record(optional(number)),
  timeline: list(object({
    startNanos: number, endNanos: number, frames: number, payloadBytes: number, ticks: number,
    msptMin: optional(number), msptMedian: optional(number), msptP95: optional(number), msptMax: optional(number),
    entities: optional(number), chunks: optional(number), players: optional(number),
  })),
});

export const replayReport = object({
  schema: number,
  replay: object({
    replayId: string, format: number, durationNanos: number, requiredFeatures: strings,
    optionalFeatures: strings, files: number, storedBytes: number,
  }),
  requirements: object({
    formatReadable: boolean, unknownRequiredFeatures: strings, adapterId: optional(string),
    protocolVersion: optional(number), payloadVersion: optional(number),
  }),
  recording: optional(recording),
  bucketNanos: number,
  tracks: list(track),
  verification: object({
    files: number, segments: number, checkpoints: number, seekPoints: number,
    findings: list(object({ severity: oneOf("ERROR", "WARNING"), path: string, message: string })),
  }),
});

const window = object({ count: number, min: number, median: number, p95: number, max: number });
const timing = object({ total: number, lastTenSeconds: window, lastMinute: window });

export const sessionDump = object({
  schema: number,
  capturedAt: string,
  session: string,
  replay: string,
  snapshot: object({
    position: number, duration: number, speed: string, status: string,
    bufferedBehind: number, bufferedAhead: number,
  }),
  metrics: object({
    open: number,
    buffering: object({ episodes: number, stalls: number, total: number, longest: number }),
    segments: object({
      loads: number, fetched: number, evictions: number, reloadsAfterEviction: number,
      load: timing, decode: timing, insert: timing,
    }),
    buffer: object({ residentSegments: number, residentFrames: number, accountedBytes: number, budgetBytes: number }),
    scheduler: object({ framesEmitted: number, framesPerSecond: number, query: timing, lag: number }),
    outbound: object({ depth: number, peak: number }),
    gc: object({ collections: number, pause: number }),
  }),
});
