import { describe, expect, test } from "bun:test";
import report from "./fixtures/report.json";
import session from "./fixtures/session.json";
import {
	bursts,
	kindColor,
	kindLabel,
	kindTotals,
	packets,
	segmentRows,
	timeline,
	totals,
	verdictOf,
	slowestTick,
	windowsWithin,
	segmentLanes,
	type SegmentRow,
	packetParts,
	playbackProblems
} from "./analysis";
import { bytes, clock, duration, share, preciseDuration } from "./format";
import { LoadError, parse } from "./load";
import type { ReplayReport } from "./model";

const fixture = report as unknown as ReplayReport;

describe("load", () => {
	test("recognises a replay report and a session dump", () => {
		expect(parse("report.json", JSON.stringify(report)).kind).toBe("report");
		expect(parse("dump.json", JSON.stringify(session)).kind).toBe("session");
	});

	test("rejects other documents with a reason", () => {
		expect(() => parse("x", "not json")).toThrow(LoadError);
		expect(() => parse("x", "[]")).toThrow("JSON object");
		expect(() => parse("x", "{}")).toThrow("neither");
		expect(() => parse("x", JSON.stringify({ ...report, schema: 2 }))).toThrow("schema 2");
		expect(() => parse("x", JSON.stringify({ ...report, tracks: [{ kind: "replay:world" }] }))).toThrow("tracks[0].id");
	});
});

describe("load refuses incomplete documents", () => {
	const broken = (source: object, change: (copy: any) => void) => {
		const copy = structuredClone(source);
		change(copy);
		return () => parse("x", JSON.stringify(copy));
	};

	test("a report that lacks what a view reads", () => {
		expect(broken(report, (r) => delete r.replay.files)).toThrow("replay.files");
		expect(broken(report, (r) => delete r.tracks[0].packets[0].name)).toThrow("tracks[0].packets[0].name");
		expect(broken(report, (r) => delete r.tracks[1].segments[0].frames)).toThrow("tracks[1].segments[0].frames");
		expect(broken(report, (r) => (r.tracks[0].kind = "OTHER"))).toThrow("tracks[0].kind");
		expect(broken(report, (r) => delete r.recording.timeline)).toThrow("recording.timeline");
		expect(broken(report, (r) => delete r.verification.checkpoints)).toThrow("verification.checkpoints");
	});

	test("a session dump that lacks what the view reads", () => {
		expect(broken(session, (s) => delete s.metrics.outbound)).toThrow("metrics.outbound");
		expect(broken(session, (s) => delete s.metrics.segments.load)).toThrow("metrics.segments.load");
		expect(broken(session, (s) => delete s.metrics.scheduler.query.lastMinute.p95)).toThrow(
			"metrics.scheduler.query.lastMinute.p95"
		);
	});

	test("times that would allocate without bound", () => {
		expect(broken(report, (r) => (r.bucketNanos = 0))).toThrow("bucketNanos");
		expect(broken(report, (r) => (r.tracks[0].density[0].startNanos = 1e30))).toThrow("startNanos");
		expect(broken(report, (r) => (r.tracks[0].density[0].startNanos = -1))).toThrow("startNanos");
	});

	test("values the server omits stay optional", () => {
		expect(broken(report, (r) => delete r.recording)).not.toThrow();
		expect(broken(report, (r) => delete r.recording.timeline[0].msptMedian)).not.toThrow();
		expect(broken(report, (r) => delete r.tracks[0].segments[0].decodeMicros)).not.toThrow();
	});
});

describe("analysis of the #16 reference recording", () => {
	test("track kinds add up to the replay", () => {
		const sums = kindTotals(fixture);
		expect(sums.map((kind) => kind.kind)).toEqual(["replay:global", "replay:world", "replay:subject", "replay:container"]);
		expect(sums.reduce((all, kind) => all + kind.frames, 0)).toBe(totals(fixture).frames);
		expect(sums.reduce((all, kind) => all + kind.tracks, 0)).toBe(fixture.tracks.length);
	});

	test("the timeline holds every frame once", () => {
		const rows = timeline(fixture, "frames");
		expect(rows.reduce((all, row) => all + row.total, 0)).toBe(totals(fixture).frames);
		for (const row of rows) {
			expect(Object.values(row.kinds).reduce((all, frames) => all + frames, 0)).toBe(row.total);
		}
	});

	test("a kind of track the viewer does not know is counted and named by its identifier", () => {
		const newer = structuredClone(fixture);
		for (const track of newer.tracks) if (track.kind === "replay:container") track.kind = "voice:audio";
		expect(kindTotals(newer).map((kind) => kind.kind)).toEqual([
			"replay:global",
			"replay:world",
			"replay:subject",
			"voice:audio"
		]);
		expect(timeline(newer, "frames").reduce((all, row) => all + row.total, 0)).toBe(totals(fixture).frames);
		expect(kindLabel("voice:audio")).toBe("voice:audio");
		expect(kindColor("voice:audio")).toBe("var(--track-other)");
	});

	test("finds the TNT burst", () => {
		const found = bursts(timeline(fixture, "frames"));
		expect(found.length).toBeGreaterThan(0);
		const widest = found.reduce((a, b) => (b.toSeconds - b.fromSeconds > a.toSeconds - a.fromSeconds ? b : a));
		expect(widest.peak).toBeGreaterThan(10_000);
	});

	test("flags segments that are slow to decode", () => {
		const rows = segmentRows(fixture);
		expect(rows.length).toBe(totals(fixture).segments);
		expect(rows.some((row) => row.slow)).toBe(true);
		expect(rows.every((row) => row.durationNanos >= 0)).toBe(true);
	});

	test("merges packets by name, largest first", () => {
		const rows = packets(fixture.tracks, "frames");
		expect(rows.reduce((all, row) => all + row.frames, 0)).toBe(totals(fixture).frames);
		for (let i = 1; i < rows.length; i++) expect(rows[i - 1]!.frames).toBeGreaterThanOrEqual(rows[i]!.frames);
	});
});

describe("format", () => {
	test("durations, clock and sizes", () => {
		expect(duration(400_000)).toBe("0.40 ms");
		expect(duration(1_048_494_800)).toBe("1.05 s");
		expect(duration(206_045_620_100)).toBe("3 min 26 s");
		expect(clock(206_045_620_100)).toBe("3:26");
		expect(bytes(90_658_013)).toBe("86.5 MiB");
		expect(bytes(512)).toBe("512 B");
	});
});

describe("the verdict of a report", () => {
	const found = (severity: "ERROR" | "WARNING") => ({ severity, path: "tracks/1", message: "found" });
	const withFindings = (...severities: ("ERROR" | "WARNING")[]) => ({
		...fixture,
		verification: { ...fixture.verification, findings: severities.map(found) }
	});

	test("follows the worst finding", () => {
		expect(verdictOf(fixture)).toEqual({ state: "intact", errors: 0, warnings: 0 });
		expect(verdictOf(withFindings("WARNING")).state).toBe("warnings");
		expect(verdictOf(withFindings("WARNING", "ERROR"))).toEqual({ state: "damaged", errors: 1, warnings: 1 });
	});
});

describe("tick windows", () => {
	const windows = [
		{ fromSeconds: 0, toSeconds: 10, median: 5, p95: 9, max: 60 },
		{ fromSeconds: 10, toSeconds: 20, median: 5, p95: 9, max: 30 }
	];

	test("are cut to the stretch that is shown", () => {
		expect(windowsWithin(windows, 4, 12).map((w) => [w.fromSeconds, w.toSeconds])).toEqual([
			[4, 10],
			[10, 12]
		]);
		expect(windowsWithin(windows, 20, 30)).toEqual([]);
	});

	test("name the slowest tick of a stretch, if one covers it", () => {
		expect(slowestTick(windows, 8, 12)?.max).toBe(60);
		expect(slowestTick(windows, 10, 12)?.max).toBe(30);
		expect(slowestTick(windows, 25, 30)).toBeUndefined();
	});
});

describe("segment lanes", () => {
	const row = (key: string, kind: SegmentRow["kind"], track: string, slow = false) =>
		({ key, kind, track, slow, dense: false }) as SegmentRow;

	test("put the state of all subjects into one lane, worlds first", () => {
		const lanes = segmentLanes([
			row("0:0", "replay:global", "Global"),
			row("1:0", "replay:subject", "Player"),
			row("2:0", "replay:subject", "minecraft:piglin"),
			row("3:0", "replay:world", "Overworld"),
			row("4:0", "replay:terrain", "Overworld terrain")
		]);
		expect(lanes.map((lane) => [lane.name, lane.tracks])).toEqual([
			["Overworld", 1],
			["Overworld terrain", 1],
			["Subjects", 2],
			["Global", 1]
		]);
	});

	test("draw slow segments on top and keep the name of a single subject track", () => {
		const [lane] = segmentLanes([row("1:0", "replay:subject", "Player", true), row("1:1", "replay:subject", "Player")]);
		expect(lane?.name).toBe("Player");
		expect(lane?.segments.map((segment) => segment.key)).toEqual(["1:1", "1:0"]);
	});
});

describe("packet parts", () => {
	const row = (name: string, frames: number, payloadBytes: number) => ({ name, frames, payloadBytes });
	const rows = [row("a", 1, 900), row("b", 90, 50), row("c", 9, 50)];

	test("takes the largest of one measure and sums up the others", () => {
		const frames = packetParts(rows, "frames", 2);
		expect(frames.parts.map((part) => part.name)).toEqual(["b", "c"]);
		expect([frames.rest, frames.total]).toEqual([1, 100]);
		expect(packetParts(rows, "payloadBytes", 2).parts[0]?.name).toBe("a");
	});

	test("writes shares with one decimal", () => {
		expect([share(712, 1000), share(1, 10_000), share(0, 10), share(1, 0)]).toEqual(["71.2%", "<0.1%", "0.0%", "–"]);
	});
});

describe("playback", () => {
	const dump = (load: number, decode: number, reloads: number) =>
		({
			metrics: {
				segments: {
					load: { lastMinute: { p95: load } },
					decode: { lastMinute: { p95: decode } },
					reloadsAfterEviction: reloads
				}
			}
		}) as unknown as Parameters<typeof playbackProblems>[0];

	test("blames storage only where decoding does not explain a slow load", () => {
		expect(playbackProblems(dump(900e6, 870e6, 1))).toEqual({ storage: false, decoding: true, buffer: true });
		expect(playbackProblems(dump(900e6, 20e6, 0))).toEqual({ storage: true, decoding: false, buffer: false });
		expect(playbackProblems(dump(30e6, 20e6, 0))).toEqual({ storage: false, decoding: false, buffer: false });
	});

	test("writes short durations in their own unit", () => {
		expect([800, 95_200, 31_104_100].map(preciseDuration)).toEqual(["800 ns", "95.2 µs", "31.1 ms"]);
	});
});
