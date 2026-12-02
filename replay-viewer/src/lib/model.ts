// The two documents the viewer opens, as the server writes them:
//   ReplayReport  - report.json of replay-analysis
//   SessionDump   - the session report of a playback session
// Their types are generated from the server's JSON schemas (bun run generate).

export type {
  Bucket,
  Finding,
  PacketCount,
  RecordingDiagnostics,
  ReplayReport,
  SegmentReport,
  TimelineWindow,
  TrackKind,
  TrackReport,
  Verification,
} from "./generated/replay-report";
export type { SessionDump, Timing, Window } from "./generated/session-report";
