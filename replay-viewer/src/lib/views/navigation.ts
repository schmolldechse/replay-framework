import type { ReplayReport, SessionDump } from "../model";

export type ViewId = "overview" | "timeline" | "segments" | "packets" | "playback";

export const VIEWS: { id: ViewId; label: string; of: "report" | "session" }[] = [
  { id: "overview", label: "Overview", of: "report" },
  { id: "timeline", label: "Timeline", of: "report" },
  { id: "segments", label: "Segments", of: "report" },
  { id: "packets", label: "Packets", of: "report" },
  { id: "playback", label: "Playback", of: "session" },
];

export interface Documents {
  report?: { name: string; report: ReplayReport };
  session?: { name: string; session: SessionDump };
}

/** The views the open documents have, in order. */
export const viewsOf = ({ report, session }: Documents) =>
  VIEWS.filter((view) => (view.of === "report" ? report : session));
