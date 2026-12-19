<script lang="ts">
	// The timeline of a report: where its load peaks and whether the server kept
	// up. Both charts show the same stretch and share the pointer.
	import { AreaChart, ChartGroup, LineChart } from "layerchart";
	import { MediaQuery } from "svelte/reactivity";
	import {
		bursts,
		KINDS,
		kindColor,
		slowestTick,
		TICK_BUDGET_MS,
		tickWindows,
		timeline,
		windowsWithin,
		type Burst,
		type TimelineMetric
	} from "#lib/analysis.ts";
	import { getReportContext, plural } from "#lib/components/report/index.ts";
	import Button from "#lib/components/ui/Button.svelte";
	import { ToggleGroupItem, ToggleGroupRoot } from "#lib/components/ui/toggle-group/index.ts";
	import { bytes, clock, compact, count } from "#lib/format.ts";

	/** The shortest stretch one can zoom to, and the room shown around a burst. */
	const SHORTEST = 10;
	const AROUND = 15;
	const NAMES = { GLOBAL: "Global", WORLD: "World", STATE: "State", BLOCK_STATE: "Block state" };

	const open = getReportContext();
	// A drag on a touch screen scrolls the page; there the bursts do the zooming.
	const touch = new MediaQuery("(pointer: coarse)");

	let metric = $state<TimelineMetric>("frames");
	let range = $state.raw<[number, number]>();
	let chosen = $state<number>();

	const report = $derived(open());
	const rows = $derived(timeline(report, metric));
	const found = $derived(bursts(timeline(report, "frames")));
	const windows = $derived(tickWindows(report));
	const slow = $derived(windows.filter((window) => window.max > TICK_BUDGET_MS).length);
	const slowest = $derived(slowestTick(windows, 0, Infinity));

	const step = $derived(report.bucketNanos / 1e9);
	// The time of the last bucket, where both axes end.
	const end = $derived(Math.max(0, rows.length - 1) * step);
	const shown = $derived<[number, number]>(range ?? [0, end]);
	const visible = $derived(rows.filter((row) => row.seconds >= shown[0] && row.seconds <= shown[1]));
	// Two points a window, so that its value holds over its whole length.
	const ticks = $derived(
		windowsWithin(windows, ...shown).flatMap((window) => [
			{ ...window, seconds: window.fromSeconds },
			{ ...window, seconds: window.toSeconds }
		])
	);

	const headline = $derived.by(() => {
		const loud = found.length ? plural(found.length, "burst") : "No bursts";
		if (!windows.length) return loud;
		if (!slow) return `${loud}, no tick over ${TICK_BUDGET_MS} ms`;
		return `${loud}, ${slow} of ${plural(windows.length, "window")} with a tick over ${TICK_BUDGET_MS} ms`;
	});

	const kinds = $derived(KINDS.filter((kind) => report.tracks.some((track) => track.kind === kind)));
	const series = $derived(kinds.map((kind) => ({ key: kind, label: NAMES[kind], value: kind, color: kindColor(kind) })));
	const TICK_SERIES = [
		{ key: "max", label: "max", value: "max", color: "var(--ink-muted)" },
		{ key: "p95", label: "95th percentile", value: "p95", color: "var(--ink-secondary)" },
		{ key: "median", label: "median", value: "median", color: "var(--accent)" }
	];

	const time = (seconds: number) => clock(seconds * 1e9);
	const short = $derived(metric === "frames" ? compact : bytes);
	const exact = $derived(metric === "frames" ? count : bytes);
	const milliseconds = (value: number) => `${value.toFixed(1)} ms`;
	const per = $derived(step === 1 ? "per second" : `per ${step} s`);

	const bands = $derived(
		found
			.filter((burst) => burst.toSeconds > shown[0] && burst.fromSeconds < shown[1])
			.map((burst) => ({
				type: "range" as const,
				layer: "below" as const,
				x: [Math.max(burst.fromSeconds, shown[0]), Math.min(burst.toSeconds, shown[1])],
				fill: "var(--burst)"
			}))
	);
	const budget = {
		type: "line" as const,
		y: TICK_BUDGET_MS,
		label: `${TICK_BUDGET_MS} ms`,
		props: { line: { stroke: "var(--warning)", dashArray: [4, 4] } }
	};

	const padding = { top: 8, right: 8, bottom: 24, left: 52 };

	function zoom(from: number, to: number) {
		// On bucket boundaries, so that the points of both charts begin and end together.
		const length = Math.ceil(Math.max(to - from, SHORTEST) / step) * step;
		const start = Math.max(0, Math.min(Math.floor(from / step) * step, end - length));
		range = [start, Math.min(end, start + length)];
	}

	const brush = $derived(
		touch.current
			? false
			: {
					zoomOnBrush: false,
					onBrushEnd: ({ brush }: { brush: { x: unknown[]; reset: () => void } }) => {
						const [from, to] = brush.x;
						// The zoom is the page's; the selection is done once it is taken.
						brush.reset();
						if (typeof from !== "number" || typeof to !== "number" || to <= from) return;
						chosen = undefined;
						zoom(from, to);
					}
				}
	);

	function jump(burst: Burst, index: number) {
		chosen = index;
		zoom(burst.fromSeconds - AROUND, burst.toSeconds + AROUND);
	}

	function reset() {
		chosen = undefined;
		range = undefined;
	}
</script>

{#snippet legend(entries: { label: string; color: string }[])}
	<ul data-legend>
		{#each entries as entry (entry.label)}
			<li style:--series={entry.color}>{entry.label}</li>
		{/each}
	</ul>
{/snippet}

<div data-timeline>
	<header>
		<div>
			<h1>{headline}</h1>
			<p>A burst is a stretch with at least four times the median frame count.</p>
		</div>
		<div data-tools>
			{#if range}
				<Button size="small" onclick={reset}>Reset zoom</Button>
			{/if}
			<ToggleGroupRoot
				type="single"
				aria-label="Measure"
				size="compact"
				selectionRequired
				bind:value={() => metric, (value) => (metric = value as TimelineMetric)}
			>
				<ToggleGroupItem value="frames">Frames</ToggleGroupItem>
				<ToggleGroupItem value="payloadBytes">Bytes</ToggleGroupItem>
			</ToggleGroupRoot>
		</div>
	</header>

	{#if found.length}
		<ul data-bursts aria-label="Bursts">
			{#each found as burst, index (burst.fromSeconds)}
				{@const tick = slowestTick(windows, burst.fromSeconds, burst.toSeconds)}
				<li>
					<button type="button" aria-pressed={chosen === index} onclick={() => jump(burst, index)}>
						<strong>{time(burst.fromSeconds)} – {time(burst.toSeconds)}</strong>
						<span>peak {count(burst.peak)} frames {per}</span>
						{#if tick}
							<span data-over={tick.max > TICK_BUDGET_MS ? "" : undefined}>slowest tick {tick.max.toFixed(0)} ms</span>
						{/if}
					</button>
				</li>
			{/each}
		</ul>
	{/if}

	{#if rows.length === 0}
		<p data-empty>This replay holds no frames.</p>
	{:else}
		<ChartGroup domain={false} brush={false} series={false}>
			<section>
				<div data-chart-head>
					<h2>{metric === "frames" ? "Frames" : "Payload"} {per}</h2>
					{@render legend(series)}
				</div>
				<div data-chart="load">
					<AreaChart
						data={visible}
						x="seconds"
						{series}
						seriesLayout="stack"
						{padding}
						{brush}
						annotations={bands}
						props={{
							xAxis: { format: time },
							yAxis: { format: short, ticks: 4 },
							area: { fillOpacity: 0.85, line: { strokeWidth: 1 } },
							tooltip: { root: { contained: "window" }, header: { format: time }, item: { format: exact } }
						}}
					/>
				</div>
			</section>

			{#if windows.length}
				<section>
					<div data-chart-head>
						<h2>Server tick time</h2>
						{@render legend(TICK_SERIES)}
					</div>
					<div data-chart="ticks">
						<LineChart
							data={ticks}
							x="seconds"
							series={TICK_SERIES}
							{padding}
							{brush}
							annotations={[...bands, budget]}
							props={{
								xAxis: { format: time },
								yAxis: { format: (value: number) => `${value} ms`, ticks: 3 },
								spline: { strokeWidth: 1.5 },
								tooltip: {
									root: { contained: "window" },
									header: { format: time },
									item: { format: milliseconds },
									// Three views of the same ticks do not add up.
									hideTotal: true
								}
							}}
						/>
					</div>
					{#if slowest}
						<p data-note>
							Slowest tick of the recording: {slowest.max.toFixed(0)} ms, between {time(slowest.fromSeconds)} and {time(
								slowest.toSeconds
							)}.
						</p>
					{/if}
				</section>
			{/if}
		</ChartGroup>

		{#if !windows.length}
			<p data-note>This report has no recording data, so there is no server tick time.</p>
		{/if}
	{/if}
</div>

<style>
	[data-timeline] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 24px;
	}

	header,
	[data-chart-head] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 8px 16px;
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
		font-size: 1rem;
	}

	header p,
	[data-note],
	[data-empty] {
		margin: 4px 0 0;
		color: var(--ink-muted);
	}

	[data-tools] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px;
	}

	/* Many bursts scroll sideways in their own row. */
	[data-bursts] {
		display: flex;
		gap: 8px;
		margin: 0;
		overflow-x: auto;
		padding: 2px;
		list-style: none;
	}

	[data-bursts] button {
		display: grid;
		min-width: 10rem;
		gap: 2px;
		border: 1px solid var(--line);
		border-radius: var(--radius-control);
		background: transparent;
		padding: 8px 12px;
		color: var(--ink-muted);
		font-size: 0.75rem;
		text-align: left;
		white-space: nowrap;
		cursor: pointer;
	}

	[data-bursts] button:hover {
		background: var(--surface-hover);
	}

	[data-bursts] button[aria-pressed="true"] {
		border-color: var(--accent);
	}

	[data-bursts] strong {
		color: var(--ink);
		font: 500 0.9375rem var(--font-display);
		font-variant-numeric: tabular-nums;
	}

	[data-bursts] [data-over] {
		color: var(--warning);
	}

	section {
		min-width: 0;
		margin-bottom: 24px;
	}

	section:last-of-type {
		margin-bottom: 0;
	}

	[data-legend] {
		display: flex;
		flex-wrap: wrap;
		gap: 4px 14px;
		margin: 0;
		padding: 0;
		color: var(--ink-secondary);
		font-size: 0.75rem;
		list-style: none;
	}

	[data-legend] li::before {
		display: inline-block;
		width: 8px;
		height: 8px;
		margin-inline-end: 6px;
		border-radius: 2px;
		background: var(--series);
		content: "";
	}

	[data-chart="load"] {
		height: 240px;
	}

	[data-chart="ticks"] {
		height: 150px;
	}

	@media (max-width: 40rem) {
		[data-chart="load"] {
			height: 180px;
		}

		[data-chart="ticks"] {
			height: 130px;
		}
	}
</style>
