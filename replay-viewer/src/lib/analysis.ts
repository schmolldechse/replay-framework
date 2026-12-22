// Derived views of a replay report: totals per track kind, the stacked
// timeline, bursts, segment outliers and packet histograms. Pure functions,
// so the tests run them on the fixtures.
import type { ReplayReport, SegmentReport, TrackKind, TrackReport, SessionDump } from "./model";

/** What the viewer knows about a kind of track, in palette order: the order is part of the color assignment. */
const KNOWN: Readonly<Record<TrackKind, { label: string; color: string }>> = {
	"replay:global": { label: "Global", color: "var(--track-global)" },
	"replay:world": { label: "World", color: "var(--track-world)" },
	"replay:subject": { label: "Subject", color: "var(--track-subject)" },
	"replay:container": { label: "Container", color: "var(--track-container)" },
	"replay:terrain": { label: "Terrain", color: "var(--track-terrain)" }
};

/** The kinds of the tracks: those the viewer knows in palette order, then any a newer server added. */
export function kindsOf(tracks: readonly { kind: TrackKind }[]): TrackKind[] {
	const present = new Set(tracks.map((track) => track.kind));
	const known = Object.keys(KNOWN).filter((kind) => present.has(kind));
	return [...known, ...[...present].filter((kind) => !(kind in KNOWN)).toSorted()];
}

/** The readable name of a kind; one the viewer does not know keeps its identifier. */
export const kindLabel = (kind: TrackKind) => KNOWN[kind]?.label ?? kind;

export const kindColor = (kind: TrackKind) => KNOWN[kind]?.color ?? "var(--track-other)";

/** What names a track, in a report or in an inspection. */
export function trackName(track: { id: number; kind: string; label?: string | null; world?: string | null }): string {
	if (track.kind === "replay:global") return "Global";
	return track.label || track.world || `${kindLabel(track.kind)} ${track.id}`;
}

export interface KindTotal {
	kind: TrackKind;
	tracks: number;
	frames: number;
	payloadBytes: number;
	storedBytes: number;
}

export function kindTotals(report: ReplayReport): KindTotal[] {
	return kindsOf(report.tracks).map((kind) => {
		const tracks = report.tracks.filter((track) => track.kind === kind);
		return {
			kind,
			tracks: tracks.length,
			frames: sum(tracks, (track) => track.frames),
			payloadBytes: sum(tracks, (track) => track.payloadBytes),
			storedBytes: sum(tracks, (track) => track.storedBytes)
		};
	});
}

export type TimelineMetric = "frames" | "payloadBytes";

/** What a stretch of time holds: in total and by kind of track. */
export interface TimelineRow {
	seconds: number;
	total: number;
	kinds: Record<TrackKind, number>;
}

/** One row per bucket from recording time zero, each track kind summed. */
export function timeline(report: ReplayReport, metric: TimelineMetric): TimelineRow[] {
	const width = report.bucketNanos;
	const length = Math.max(
		0,
		...report.tracks.flatMap((track) => track.density.map((bucket) => Math.floor(bucket.startNanos / width) + 1))
	);
	const kinds = kindsOf(report.tracks);
	const rows: TimelineRow[] = Array.from({ length }, (_, index) => ({
		seconds: (index * width) / 1e9,
		total: 0,
		kinds: Object.fromEntries(kinds.map((kind) => [kind, 0]))
	}));
	for (const track of report.tracks) {
		for (const bucket of track.density) {
			const row = rows[Math.floor(bucket.startNanos / width)];
			if (!row) continue;
			row.kinds[track.kind] = (row.kinds[track.kind] ?? 0) + bucket[metric];
			row.total += bucket[metric];
		}
	}
	return rows;
}

export interface Burst {
	fromSeconds: number;
	toSeconds: number;
	peak: number;
}

/**
 * Runs of buckets far above the usual load: at least `factor` times the
 * median of the non-empty buckets. Adjacent runs closer than `gap` buckets
 * merge.
 */
export function bursts(rows: TimelineRow[], factor = 4, gap = 3): Burst[] {
	const busy = rows
		.map((row) => row.total)
		.filter((value) => value > 0)
		.sort((a, b) => a - b);
	if (busy.length < 4) return [];
	const median = busy[Math.floor(busy.length / 2)] ?? 0;
	const threshold = Math.max(median * factor, 1);
	const step = rows.length > 1 ? (rows[1]?.seconds ?? 0) - (rows[0]?.seconds ?? 0) : 1;
	const found: Burst[] = [];
	for (const row of rows) {
		if (row.total < threshold) continue;
		const last = found.at(-1);
		if (last && row.seconds - last.toSeconds <= gap * step) {
			last.toSeconds = row.seconds + step;
			last.peak = Math.max(last.peak, row.total);
		} else {
			found.push({ fromSeconds: row.seconds, toSeconds: row.seconds + step, peak: row.total });
		}
	}
	return found;
}

/** The time of one server tick at 20 ticks per second. */
export const TICK_BUDGET_MS = 50;

/** The tick time of one window of the recording, in milliseconds per tick. */
export interface TickWindow {
	fromSeconds: number;
	toSeconds: number;
	median: number;
	p95: number;
	max: number;
}

/** The windows in which ticks were measured; one without a tick has no time. */
export const tickWindows = (report: ReplayReport): TickWindow[] =>
	(report.recording?.timeline ?? []).flatMap(({ startNanos, endNanos, msptMedian, msptP95, msptMax }) =>
		msptMedian == null || msptP95 == null || msptMax == null
			? []
			: [{ fromSeconds: startNanos / 1e9, toSeconds: endNanos / 1e9, median: msptMedian, p95: msptP95, max: msptMax }]
	);

/** The windows that overlap a stretch of the recording, cut to it. */
export const windowsWithin = (windows: TickWindow[], fromSeconds: number, toSeconds: number): TickWindow[] =>
	windows
		.filter((window) => window.toSeconds > fromSeconds && window.fromSeconds < toSeconds)
		.map((window) => ({
			...window,
			fromSeconds: Math.max(window.fromSeconds, fromSeconds),
			toSeconds: Math.min(window.toSeconds, toSeconds)
		}));

/** The slowest tick of a stretch of the recording, or `undefined` when no window covers it. */
export function slowestTick(windows: TickWindow[], fromSeconds: number, toSeconds: number): TickWindow | undefined {
	let slowest: TickWindow | undefined;
	for (const window of windows) {
		if (window.toSeconds <= fromSeconds || window.fromSeconds >= toSeconds) continue;
		if (!slowest || window.max > slowest.max) slowest = window;
	}
	return slowest;
}

/** A segment that takes long to decode, the cost a seek pays. */
export const SLOW_DECODE_MICROS = 250_000;
/** A segment whose busiest tick holds this many frames or more. */
export const DENSE_FRAMES_PER_TICK = 1_000;

export interface SegmentRow extends SegmentReport {
	key: string;
	track: string;
	kind: TrackKind;
	durationNanos: number;
	slow: boolean;
	dense: boolean;
}

export function segmentRows(report: ReplayReport): SegmentRow[] {
	return report.tracks.flatMap((track) =>
		track.segments.map((segment) => ({
			...segment,
			key: `${track.id}:${segment.ordinal}`,
			track: trackName(track),
			kind: track.kind,
			durationNanos: segment.endNanos - segment.startNanos,
			slow: (segment.decodeMicros ?? 0) >= SLOW_DECODE_MICROS,
			dense: segment.peakFramesPerTick >= DENSE_FRAMES_PER_TICK
		}))
	);
}

/** A row of segments on the time axis: one track, or all subjects' state together. */
export interface SegmentLane {
	key: string;
	name: string;
	kind: TrackKind;
	tracks: number;
	segments: SegmentRow[];
}

const LANE_ORDER: readonly TrackKind[] = ["replay:world", "replay:terrain", "replay:container", "replay:subject"];

/** Places a kind among the lanes; the global track and kinds the viewer does not know come last. */
const laneOrder = (kind: TrackKind) => {
	const position = LANE_ORDER.indexOf(kind);
	return position < 0 ? LANE_ORDER.length : position;
};

/**
 * The lanes of the segments, worlds first. A recording has a track per
 * subject, so those share one lane. Segments that are slow or dense come last
 * in a lane, so that they are drawn on top.
 */
export function segmentLanes(rows: SegmentRow[]): SegmentLane[] {
	const lanes = new Map<string, SegmentLane & { ids: Set<string> }>();
	for (const row of rows) {
		const id = row.key.slice(0, row.key.indexOf(":"));
		const key = row.kind === "replay:subject" ? row.kind : id;
		const lane = lanes.get(key) ?? { key, name: row.track, kind: row.kind, tracks: 0, segments: [], ids: new Set<string>() };
		lane.ids.add(id);
		lane.segments.push(row);
		lanes.set(key, lane);
	}
	return [...lanes.values()]
		.map(({ ids, segments, ...lane }) => ({
			...lane,
			name: ids.size > 1 ? "Subjects" : lane.name,
			tracks: ids.size,
			segments: segments.toSorted((a, b) => Number(a.slow || a.dense) - Number(b.slow || b.dense))
		}))
		.sort((a, b) => laneOrder(a.kind) - laneOrder(b.kind));
}

/**
 * Which stations of a session's way from storage to the viewer need a look.
 * Loading covers decoding, so storage is only meant where decoding is not what
 * makes a load slow.
 */
export function playbackProblems({ metrics }: SessionDump) {
	const slow = (nanos: number) => nanos >= SLOW_DECODE_MICROS * 1000;
	const decoding = slow(metrics.segments.decode.lastMinute.p95);
	return {
		storage: !decoding && slow(metrics.segments.load.lastMinute.p95),
		decoding,
		buffer: metrics.segments.reloadsAfterEviction > 0
	};
}

export interface PacketRow {
	name: string;
	frames: number;
	payloadBytes: number;
}

/** Packet types of the given tracks, merged by name, largest first. */
export function packets(tracks: TrackReport[], by: keyof Omit<PacketRow, "name">): PacketRow[] {
	const merged = new Map<string, PacketRow>();
	for (const track of tracks) {
		for (const packet of track.packets) {
			const row = merged.get(packet.name) ?? { name: packet.name, frames: 0, payloadBytes: 0 };
			row.frames += packet.frames;
			row.payloadBytes += packet.payloadBytes;
			merged.set(packet.name, row);
		}
	}
	return [...merged.values()].sort((a, b) => b[by] - a[by]);
}

/**
 * How the whole of one measure divides: the largest types, largest first, and
 * what all the others amount to together.
 */
export function packetParts(rows: PacketRow[], by: keyof Omit<PacketRow, "name">, limit: number) {
	const sorted = rows.toSorted((a, b) => b[by] - a[by]);
	return {
		parts: sorted.slice(0, limit).filter((row) => row[by] > 0),
		rest: sum(sorted.slice(limit), (row) => row[by]),
		total: sum(sorted, (row) => row[by])
	};
}

export function totals(report: ReplayReport) {
	return {
		frames: sum(report.tracks, (track) => track.frames),
		payloadBytes: sum(report.tracks, (track) => track.payloadBytes),
		segments: sum(report.tracks, (track) => track.segments.length),
		peakFramesPerTick: Math.max(0, ...report.tracks.map((track) => track.peakFramesPerTick))
	};
}

function sum<T>(items: T[], value: (item: T) => number): number {
	return items.reduce((total, item) => total + value(item), 0);
}

export interface Verdict {
	state: "intact" | "warnings" | "damaged";
	errors: number;
	warnings: number;
}

/** Whether the replay is in order, by what the verification found. */
export function verdictOf(report: ReplayReport): Verdict {
	const errors = report.verification.findings.filter((finding) => finding.severity === "ERROR").length;
	const warnings = report.verification.findings.filter((finding) => finding.severity === "WARNING").length;
	return { state: errors ? "damaged" : warnings ? "warnings" : "intact", errors, warnings };
}
