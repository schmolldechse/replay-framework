// Positions on the recording's timeline as the inspector shows and reads them.
import { clock } from "../format";

/** A position to the millisecond: 3:26.050. */
export function precise(nanos: number): string {
  const millis = Math.floor(Math.max(0, nanos) / 1e6);
  return `${clock(millis * 1e6)}.${String(millis % 1000).padStart(3, "0")}`;
}

/**
 * Reads `12`, `12.5`, `3:26`, `3:26.050` or `1:02:03` as nanoseconds;
 * undefined when the text is no position.
 */
export function parsePosition(text: string): number | undefined {
  const match = /^(?:(?:(\d+):)?(\d+):)?(\d+)(?:\.(\d{1,3}))?$/.exec(text.trim());
  if (!match) return undefined;
  const [, hours, minutes, seconds, fraction] = match;
  // Only the first part may exceed its unit.
  if (minutes !== undefined && Number(seconds) > 59) return undefined;
  if (hours !== undefined && Number(minutes) > 59) return undefined;
  const total = Number(hours ?? 0) * 3600 + Number(minutes ?? 0) * 60 + Number(seconds);
  return (total * 1000 + Number((fraction ?? "").padEnd(3, "0"))) * 1e6;
}
