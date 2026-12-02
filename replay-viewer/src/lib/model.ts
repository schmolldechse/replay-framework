// The two inputs of the viewer, as written by the server:
//   ReplayReport  - `report.json` of replay-analysis (ReplayReportCodec)
//   SessionDump   - `/replay debug dump` of the example plugin
// Times are nanoseconds, sizes bytes. Optional fields are omitted from the
// JSON when the server has no value.

export type TrackKind = "GLOBAL" | "WORLD" | "STATE" | "BLOCK_STATE";

export interface ReplayReport {
  schema: number;
  generator: string;
  replay: {
    replayId: string;
    format: number;
    durationNanos: number;
    requiredFeatures: string[];
    optionalFeatures: string[];
    files: number;
    storedBytes: number;
  };
  requirements: {
    formatReadable: boolean;
    unknownRequiredFeatures: string[];
    adapterId?: string;
    protocolVersion?: number;
    payloadVersion?: number;
    registryFingerprint?: string;
  };
  recording?: RecordingDiagnostics;
  bucketNanos: number;
  tracks: TrackReport[];
  verification: Verification;
}

export interface TrackReport {
  id: number;
  kind: TrackKind;
  label: string;
  world?: string;
  subjectKind?: "PLAYER" | "ENTITY";
  checkpoints: number;
  storedBytes: number;
  frames: number;
  payloadBytes: number;
  ticks: number;
  peakFramesPerTick: number;
  segments: SegmentReport[];
  packets: PacketCount[];
  density: Bucket[];
}

export interface SegmentReport {
  ordinal: number;
  startNanos: number;
  endNanos: number;
  frames: number;
  payloadBytes: number;
  storedBytes: number;
  ticks: number;
  peakFramesPerTick: number;
  decodeMicros?: number;
}

export interface PacketCount {
  packetId: number;
  name: string;
  frames: number;
  payloadBytes: number;
}

export interface Bucket {
  startNanos: number;
  frames: number;
  payloadBytes: number;
  ticks: number;
  peakFramesPerTick: number;
}

export interface Verification {
  files: number;
  segments: number;
  checkpoints: number;
  seekPoints: number;
  findings: Finding[];
}

export interface Finding {
  severity: "ERROR" | "WARNING";
  path: string;
  message: string;
}

export interface RecordingDiagnostics {
  schema: number;
  environment: Record<string, string | number>;
  limits: Record<string, number>;
  health: Record<string, number>;
  timeline: TimelineWindow[];
}

export interface TimelineWindow {
  startNanos: number;
  endNanos: number;
  frames: number;
  payloadBytes: number;
  ticks: number;
  msptMin?: number;
  msptMedian?: number;
  msptP95?: number;
  msptMax?: number;
  entities?: number;
  chunks?: number;
  players?: number;
}

export interface Window {
  count: number;
  min: number;
  median: number;
  p95: number;
  max: number;
}

export interface Timing {
  total: number;
  lastTenSeconds: Window;
  lastMinute: Window;
}

export interface SessionDump {
  schema: number;
  capturedAt: string;
  session: string;
  replay: string;
  snapshot: {
    position: number;
    duration: number;
    speed: string;
    status: string;
    bufferedBehind: number;
    bufferedAhead: number;
  };
  metrics: {
    open: number;
    buffering: { episodes: number; stalls: number; total: number; longest: number };
    segments: {
      loads: number;
      fetched: number;
      evictions: number;
      reloadsAfterEviction: number;
      load: Timing;
      decode: Timing;
      insert: Timing;
    };
    buffer: { residentSegments: number; residentFrames: number; accountedBytes: number; budgetBytes: number };
    scheduler: { framesEmitted: number; framesPerSecond: number; query: Timing; lag: number };
    outbound: { depth: number; peak: number };
    gc: { collections: number; pause: number };
  };
}
