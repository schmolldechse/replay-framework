<script lang="ts">
	// A session dump: one playback session at one moment. It follows the way of
	// the data, from storage to the viewer, and marks where it is held up.
	import CircleCheck from "@lucide/svelte/icons/circle-check";
	import TriangleAlert from "@lucide/svelte/icons/triangle-alert";
	import { playbackProblems } from "#lib/analysis.ts";
	import { getSessionContext, plural } from "#lib/components/report/index.ts";
	import { bytes, clock, count, dateTime, duration, percent, preciseDuration } from "#lib/format.ts";
	import type { Window } from "#lib/model.ts";

	interface Entry {
		term: string;
		value: string;
		over?: boolean;
	}

	interface Station {
		name: string;
		figure: string;
		unit: string;
		over: boolean;
		entries: Entry[];
	}

	const open = getSessionContext();

	const dump = $derived(open().session);
	const metrics = $derived(dump.metrics);
	const snapshot = $derived(dump.snapshot);
	const problems = $derived(playbackProblems(dump));
	const stalls = $derived(metrics.buffering.stalls);

	/** A part of the replay's length, for the position bar. */
	const at = (nanos: number) => (snapshot.duration > 0 ? Math.min(100, Math.max(0, (100 * nanos) / snapshot.duration)) : 0);
	const from = $derived(at(snapshot.position - snapshot.bufferedBehind));
	const to = $derived(at(snapshot.position + snapshot.bufferedAhead));

	/** A window without samples has no values, only zeros. */
	const timed = (window: Window, value: "median" | "p95" | "max") => (window.count > 0 ? preciseDuration(window[value]) : "–");

	const summary = $derived.by(() => {
		const { open, buffering } = metrics;
		const waited = buffering.episodes
			? `${duration(buffering.total)} of buffering in ${plural(buffering.episodes, "episode")}, the longest ${duration(buffering.longest)}`
			: "no buffering";
		const now = buffering.current == null ? "" : ` · buffering for ${duration(buffering.current)} at that moment`;
		return `Open for ${duration(open)} · ${waited}${now}`;
	});

	const stations = $derived.by<Station[]>(() => {
		const { segments, buffer, scheduler, outbound } = metrics;
		const load = segments.load.lastMinute;
		const decode = segments.decode.lastMinute;
		return [
			{
				name: "Storage",
				figure: count(segments.fetched),
				unit: `of ${plural(segments.loads, "load")} fetched`,
				over: problems.storage,
				entries: [
					{ term: "Load, median", value: timed(load, "median") },
					{ term: "Load, 95th", value: timed(load, "p95"), over: problems.storage || problems.decoding }
				]
			},
			{
				name: "Decoding",
				figure: timed(decode, "p95"),
				unit: "95th percentile",
				over: problems.decoding,
				entries: [
					{ term: "Median", value: timed(decode, "median") },
					{ term: "Max", value: timed(decode, "max") }
				]
			},
			{
				name: "Buffer",
				figure: percent(buffer.accountedBytes, buffer.budgetBytes),
				unit: `of ${bytes(buffer.budgetBytes)} in use`,
				over: problems.buffer,
				entries: [
					{ term: "Insert, 95th", value: timed(segments.insert.lastMinute, "p95") },
					{ term: "Segments held", value: count(buffer.residentSegments) },
					{ term: "Frames held", value: count(buffer.residentFrames) },
					{ term: "Dropped", value: count(segments.evictions) },
					{ term: "Loaded again", value: count(segments.reloadsAfterEviction), over: problems.buffer }
				]
			},
			{
				name: "Sending",
				figure: count(scheduler.framesPerSecond),
				unit: "frames per second",
				over: false,
				entries: [
					{ term: "Frames sent", value: count(scheduler.framesEmitted) },
					{ term: "Query, 95th", value: timed(scheduler.query.lastMinute, "p95") },
					{ term: "Behind", value: preciseDuration(scheduler.lag) },
					{ term: "Waiting", value: count(outbound.depth) },
					{ term: "Waiting, peak", value: count(outbound.peak) }
				]
			}
		];
	});

	const server = $derived<Entry[]>([
		{ term: "Garbage collections", value: count(metrics.gc.collections) },
		{ term: "Paused in total", value: duration(metrics.gc.pause) }
	]);
</script>

{#snippet list(entries: Entry[])}
	<dl>
		{#each entries as entry (entry.term)}
			<div>
				<dt>{entry.term}</dt>
				<dd data-over={entry.over ? "" : undefined}>{entry.value}</dd>
			</div>
		{/each}
	</dl>
{/snippet}

<div data-playback>
	<header data-verdict={stalls ? "stalled" : "steady"}>
		{#if stalls}
			<TriangleAlert size={22} aria-hidden="true" />
		{:else}
			<CircleCheck size={22} aria-hidden="true" />
		{/if}
		<div>
			<h1>{stalls ? `${plural(stalls, "stall")} while playing` : "Playback never stalled"}</h1>
			<p>{summary}</p>
			{#if open().replayMatches === false}
				<p data-mismatch>This dump is of another replay than the open report.</p>
			{/if}
		</div>
	</header>

	<div>
		<div
			data-position
			role="img"
			aria-label="Position {clock(snapshot.position)} of {clock(snapshot.duration)}, buffered {duration(
				snapshot.bufferedAhead
			)} ahead"
		>
			<span data-buffered style:left="{from}%" style:width="{to - from}%"></span>
			<span data-head style:left="{at(snapshot.position)}%"></span>
		</div>
		<div data-position-text>
			<span>
				{clock(snapshot.position)} of {clock(snapshot.duration)} · {snapshot.status.toLowerCase()} at {snapshot.speed.toLowerCase()}
				speed
			</span>
			<span>Buffered {duration(snapshot.bufferedBehind)} behind, {duration(snapshot.bufferedAhead)} ahead</span>
		</div>
	</div>

	<ol data-chain>
		{#each stations as station (station.name)}
			<li data-over={station.over ? "" : undefined}>
				<h2>
					{station.name}{#if station.over}<span data-spoken>, needs a look</span>{/if}
				</h2>
				<p data-figure>{station.figure}</p>
				<p data-unit>{station.unit}</p>
				{@render list(station.entries)}
			</li>
		{/each}
	</ol>

	<section data-server>
		<h2>Server</h2>
		{@render list(server)}
		<p data-note>
			Timings are of the minute before the dump was captured, {dateTime(dump.capturedAt)}. Garbage collection counts for the
			whole server.
		</p>
	</section>
</div>

<style>
	[data-playback] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 28px;
	}

	h1 {
		margin: 0;
		font-size: 1.375rem;
		font-weight: 500;
		line-height: 1.2;
		text-wrap: balance;
	}

	h2 {
		margin: 0;
		font-size: 0.9375rem;
	}

	[data-verdict] {
		--tone: var(--healthy);
		--tone-ink: var(--healthy-text);
		display: flex;
		gap: 12px;
		border-left: 3px solid var(--tone);
		padding: 2px 0 2px 14px;
	}

	[data-verdict="stalled"] {
		--tone: var(--stall);
		--tone-ink: var(--stall);
	}

	[data-verdict] > :global(svg) {
		flex: none;
		color: var(--tone-ink);
	}

	[data-verdict] p {
		margin: 4px 0 0;
		color: var(--ink-muted);
	}

	[data-verdict] [data-mismatch] {
		color: var(--warning);
	}

	[data-position] {
		position: relative;
		height: 14px;
		border-radius: 4px;
		background: var(--line);
	}

	[data-buffered] {
		position: absolute;
		top: 0;
		bottom: 0;
		background: var(--surface-selected);
		box-shadow: inset 0 0 0 1px var(--accent);
	}

	[data-head] {
		position: absolute;
		top: -5px;
		bottom: -5px;
		width: 3px;
		margin-left: -1.5px;
		border-radius: 2px;
		background: var(--ink);
	}

	[data-position-text] {
		display: flex;
		flex-wrap: wrap;
		justify-content: space-between;
		gap: 4px 16px;
		margin-top: 10px;
		color: var(--ink-secondary);
		font-size: 0.8125rem;
		font-variant-numeric: tabular-nums;
	}

	/* One column from top to bottom. From 60rem on it runs from left to right. */
	[data-chain] {
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		gap: 22px;
		margin: 0;
		padding: 0;
		list-style: none;
	}

	[data-chain] li {
		position: relative;
		min-width: 0;
		border-left: 3px solid var(--line-control);
		padding-left: 12px;
	}

	[data-chain] li[data-over] {
		border-color: var(--stall);
	}

	[data-figure] {
		margin: 8px 0 2px;
		font: 500 1.5rem/1.2 var(--font-display);
		font-variant-numeric: tabular-nums;
	}

	li[data-over] [data-figure] {
		color: var(--stall);
	}

	[data-unit] {
		margin: 0 0 10px;
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	dl {
		margin: 0;
		font-size: 0.8125rem;
	}

	dl > div {
		display: flex;
		justify-content: space-between;
		gap: 14px;
		border-top: 1px solid var(--line);
		padding: 7px 0;
	}

	dt {
		color: var(--ink-muted);
	}

	dd {
		margin: 0;
		font-variant-numeric: tabular-nums;
		text-align: right;
	}

	dd[data-over] {
		color: var(--stall);
		font-weight: 600;
	}

	[data-server] {
		max-width: 20rem;
	}

	[data-server] h2 {
		margin-bottom: 10px;
	}

	[data-note] {
		margin: 8px 0 0;
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	[data-spoken] {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	@media (min-width: 60rem) {
		[data-chain] {
			grid-template-columns: repeat(4, minmax(0, 1fr));
		}

		[data-chain] li {
			border-top: 3px solid var(--line-control);
			border-left: 0;
			padding: 12px 0 0;
		}

		[data-chain] li:not(:last-child)::after {
			position: absolute;
			top: -13px;
			right: -18px;
			color: var(--ink-muted);
			content: "→" / "";
		}
	}

	@media (forced-colors: active) {
		[data-position],
		[data-buffered] {
			border: 1px solid CanvasText;
		}

		[data-head] {
			background: Highlight;
		}
	}
</style>
