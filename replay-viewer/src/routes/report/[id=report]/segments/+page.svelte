<script lang="ts">
	// The segments of a report: which of them make playing or seeking expensive
	// and where in the replay they lie.
	import { tick } from "svelte";
	import {
		DENSE_FRAMES_PER_TICK,
		KINDS,
		kindColor,
		segmentLanes,
		segmentRows,
		SLOW_DECODE_MICROS,
		type SegmentRow
	} from "#lib/analysis.ts";
	import { getReportContext, plural } from "#lib/components/report/index.ts";

	import { deriveModel, prepareRows } from "#lib/components/ui/table/data-table-model.ts";
	import { createDataTableState, DataTable, type DataTableColumn } from "#lib/components/ui/table/index.ts";
	import { ToggleGroupItem, ToggleGroupRoot } from "#lib/components/ui/toggle-group/index.ts";
	import { bytes, clock, count, duration } from "#lib/format.ts";

	const NAMES = { GLOBAL: "Global", WORLD: "World", STATE: "State", BLOCK_STATE: "Block state" };

	const open = getReportContext();

	let only = $state<string[]>([]);
	let marked = $state<string>();
	let table = $state(createDataTableState({ sorting: { columnId: "decode", direction: "descending" }, pageSize: 25 }));
	let list: HTMLElement | undefined = $state();

	const report = $derived(open());
	const segments = $derived(segmentRows(report));
	const lanes = $derived(segmentLanes(segments));
	const outliers = $derived(segments.filter(isOutlier).length);
	const timed = $derived(segments.filter((segment) => segment.decodeMicros != null));
	const slowest = $derived(timed.reduce((most, segment) => Math.max(most, segment.decodeMicros ?? 0), 0));
	const rows = $derived(only.length ? segments.filter(isOutlier) : segments);
	const end = $derived(segments.reduce((last, segment) => Math.max(last, segment.endNanos), report.replay.durationNanos) || 1);

	function isOutlier(segment: SegmentRow) {
		return segment.slow || segment.dense;
	}

	const headline = $derived.by(() => {
		if (!outliers) return "No segment is slow or dense";
		return `${outliers} of ${plural(segments.length, "segment")} ${outliers === 1 ? "is" : "are"} slow or dense`;
	});
	const explanation = $derived.by(() => {
		const dense = `Dense: ${count(DENSE_FRAMES_PER_TICK)} frames or more in one tick.`;
		if (!timed.length) return `This report has no decode times. ${dense}`;
		if (!outliers) return `A seek waits at most ${duration(slowest * 1000)} for a segment to decode.`;
		return `Slow: ${duration(SLOW_DECODE_MICROS * 1000)} or more to decode, which a seek waits for. ${dense}`;
	});

	const name = (segment: SegmentRow) => `${segment.track} #${segment.ordinal}`;
	const described = (segment: SegmentRow) =>
		[
			name(segment),
			`at ${clock(segment.startNanos)}`,
			segment.decodeMicros == null ? "" : `decodes in ${duration(segment.decodeMicros * 1000)}`,
			segment.slow ? "slow" : "",
			segment.dense ? "dense" : ""
		]
			.filter(Boolean)
			.join(", ");

	const columns: DataTableColumn<SegmentRow>[] = [
		{ id: "track", label: "Track", getValue: (s) => s.track, sort: "text", cell: trackCell },
		{
			id: "kind",
			label: "Kind",
			getValue: (s) => s.kind,
			sort: "text",
			filter: { type: "select", options: KINDS.map((kind) => ({ value: kind, label: NAMES[kind] })) },
			cell: kindCell
		},
		{ id: "ordinal", label: "#", align: "end", getValue: (s) => s.ordinal, sort: "number" },
		{ id: "start", label: "Start", align: "end", getValue: (s) => s.startNanos, sort: "number", cell: startCell },
		{ id: "length", label: "Length", align: "end", getValue: (s) => s.durationNanos, sort: "number", cell: lengthCell },
		{ id: "frames", label: "Frames", align: "end", getValue: (s) => s.frames, sort: "number", cell: framesCell },
		{ id: "stored", label: "Stored", align: "end", getValue: (s) => s.storedBytes, sort: "number", cell: storedCell },
		{ id: "peak", label: "Peak / tick", align: "end", getValue: (s) => s.peakFramesPerTick, sort: "number", cell: peakCell },
		{ id: "decode", label: "Decode", align: "end", getValue: (s) => s.decodeMicros, sort: "number", cell: decodeCell }
	];

	/** Marks a segment of the lanes in the table and brings its row into view. */
	async function show(segment: SegmentRow) {
		marked = segment.key;
		// A filter may hide the row: then the filters go.
		const kind = table.columnFilters.kind;
		if (kind && kind !== segment.kind) table = { ...table, columnFilters: {} };
		if (only.length && !isOutlier(segment)) only = [];
		const sorted = deriveModel(
			prepareRows(rows, columns, (row) => row.key),
			columns,
			{ ...table, page: 1, pageSize: Math.max(rows.length, 1) },
			false
		).visible;
		const index = sorted.findIndex((entry) => entry.id === segment.key);
		table = { ...table, page: Math.floor(Math.max(index, 0) / table.pageSize) + 1 };
		await tick();
		list?.querySelector(`[data-row-id="${segment.key}"]`)?.scrollIntoView({ block: "nearest" });
	}
</script>

{#snippet trackCell(segment: SegmentRow)}
	<span data-track-kind style:--kind={kindColor(segment.kind)}>
		{segment.track}<span data-ordinal>#{segment.ordinal}</span>
	</span>
{/snippet}
{#snippet kindCell(segment: SegmentRow)}{NAMES[segment.kind]}{/snippet}
{#snippet startCell(segment: SegmentRow)}{clock(segment.startNanos)}{/snippet}
{#snippet lengthCell(segment: SegmentRow)}{duration(segment.durationNanos)}{/snippet}
{#snippet framesCell(segment: SegmentRow)}{count(segment.frames)}{/snippet}
{#snippet storedCell(segment: SegmentRow)}{bytes(segment.storedBytes)}{/snippet}
{#snippet peakCell(segment: SegmentRow)}
	<span data-over={segment.dense ? "" : undefined}>{count(segment.peakFramesPerTick)}</span>
	{#if segment.dense}<span data-spoken>dense</span>{/if}
{/snippet}
{#snippet decodeCell(segment: SegmentRow)}
	<span data-over={segment.slow ? "" : undefined}>
		{segment.decodeMicros == null ? "–" : duration(segment.decodeMicros * 1000)}
	</span>
	{#if segment.slow}<span data-spoken>slow</span>{/if}
{/snippet}

<div data-segments>
	<header>
		<h1>{headline}</h1>
		<p>{explanation}</p>
	</header>

	{#if segments.length === 0}
		<p data-empty>This replay holds no segments.</p>
	{:else}
		<section>
			<div data-head>
				<h2>Segments over time</h2>
				<ul data-legend>
					<li>within limits</li>
					<li data-over>slow or dense</li>
				</ul>
			</div>
			<ul data-lanes>
				{#each lanes as lane (lane.key)}
					<li>
						<span data-lane-name style:--kind={kindColor(lane.kind)}>
							{lane.name}
							{#if lane.tracks > 1}
								<small>{plural(lane.tracks, "track")}</small>
							{:else if lane.kind === "BLOCK_STATE"}
								<small>block state</small>
							{/if}
						</span>
						<div data-lane>
							{#each lane.segments as segment (segment.key)}
								<!-- The table holds every segment: only the outliers are tab stops. -->
								<button
									type="button"
									tabindex={isOutlier(segment) ? 0 : -1}
									data-over={isOutlier(segment) ? "" : undefined}
									aria-pressed={marked === segment.key}
									aria-label={described(segment)}
									title={described(segment)}
									style:left="{(100 * segment.startNanos) / end}%"
									style:width="{(100 * segment.durationNanos) / end}%"
									onclick={() => show(segment)}
								></button>
							{/each}
						</div>
					</li>
				{/each}
			</ul>
			<div data-axis aria-hidden="true">
				{#each [0, 1, 2, 3, 4] as quarter (quarter)}
					<span>{clock((end * quarter) / 4)}</span>
				{/each}
			</div>
		</section>

		<section data-table bind:this={list}>
			<h2>All segments</h2>
			<DataTable
				label="Segments"
				data={rows}
				{columns}
				getRowId={(segment) => segment.key}
				bind:state={table}
				markedRowId={marked}
				searchable={false}
			>
				{#snippet actions()}
					<ToggleGroupRoot type="multiple" aria-label="Filter segments" bind:value={only}>
						<ToggleGroupItem value="outliers">Only slow or dense</ToggleGroupItem>
					</ToggleGroupRoot>
				{/snippet}
			</DataTable>
		</section>
	{/if}
</div>

<style>
	[data-segments] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 28px;
	}

	section {
		min-width: 0;
	}

	h1 {
		margin: 0;
		font-size: 1.375rem;
		font-weight: 500;
		line-height: 1.2;
		text-wrap: balance;
	}

	h2 {
		margin: 0 0 10px;
		font-size: 1rem;
	}

	header p,
	[data-empty] {
		margin: 4px 0 0;
		color: var(--ink-muted);
	}

	[data-head] {
		display: flex;
		flex-wrap: wrap;
		align-items: baseline;
		justify-content: space-between;
		gap: 4px 16px;
	}

	ul {
		margin: 0;
		padding: 0;
		list-style: none;
	}

	[data-legend] {
		display: flex;
		gap: 14px;
		margin-bottom: 10px;
		color: var(--ink-secondary);
		font-size: 0.75rem;
	}

	[data-legend] li::before {
		display: inline-block;
		width: 12px;
		height: 8px;
		margin-inline-end: 6px;
		border-radius: 2px;
		background: var(--line-strong);
		content: "";
	}

	[data-legend] li[data-over]::before {
		background: var(--stall);
	}

	[data-lanes] {
		border-top: 1px solid var(--line);
	}

	[data-lanes] li {
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		gap: 4px 12px;
		align-items: center;
		border-bottom: 1px solid var(--line);
		padding: 6px 0;
	}

	[data-lane-name] {
		overflow: hidden;
		color: var(--ink-secondary);
		font-size: 0.8125rem;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	[data-lane-name]::before,
	[data-track-kind]::before {
		display: inline-block;
		width: 8px;
		height: 8px;
		margin-inline-end: 8px;
		border-radius: 2px;
		background: var(--kind);
		content: "";
	}

	small {
		margin-inline-start: 6px;
		color: var(--ink-muted);
	}

	[data-lane] {
		position: relative;
		height: 18px;
	}

	[data-lane] button {
		position: absolute;
		top: 0;
		bottom: 0;
		min-width: 4px;
		border: 0;
		border-inline: 1px solid var(--surface-page);
		border-radius: 3px;
		background: var(--line-strong);
		padding: 0;
		cursor: pointer;
	}

	[data-lane] button:hover {
		background: var(--line-control);
	}

	[data-lane] button[data-over] {
		background: var(--stall);
	}

	[data-lane] button[aria-pressed="true"] {
		z-index: 1;
		outline: 2px solid var(--ink);
		outline-offset: 1px;
	}

	[data-axis] {
		display: flex;
		justify-content: space-between;
		margin-top: 4px;
		color: var(--ink-muted);
		font: 0.6875rem var(--font-mono);
	}

	[data-table] :global([data-data-table-actions] button) {
		white-space: nowrap;
	}

	[data-table] [data-over] {
		color: var(--stall);
		font-weight: 600;
	}

	[data-spoken] {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	/* The ordinal has its own column where there is room. */
	[data-ordinal] {
		display: none;
	}

	/* On a phone the table keeps the segment and what makes it expensive. */
	@media (max-width: 40rem) {
		[data-table] :global(tr > :is(:nth-child(2), :nth-child(3), :nth-child(4), :nth-child(5), :nth-child(6), :nth-child(7))) {
			display: none;
		}

		[data-table] :global(td:first-child) {
			white-space: normal;
			overflow-wrap: anywhere;
		}

		/* A long name wraps beside its swatch, not under it. */
		[data-track-kind] {
			position: relative;
			display: inline-block;
			padding-inline-start: 16px;
		}

		[data-track-kind]::before {
			position: absolute;
			inset-inline-start: 0;
			top: 0.45em;
		}

		[data-ordinal] {
			display: inline;
			margin-inline-start: 0.4em;
		}
	}

	@media (min-width: 40rem) {
		[data-lanes] li {
			grid-template-columns: 13rem minmax(0, 1fr);
		}

		[data-axis] {
			margin-inline-start: calc(13rem + 12px);
		}
	}

	@media (forced-colors: active) {
		[data-lane] button {
			background: GrayText;
		}

		[data-lane] button[data-over] {
			background: Highlight;
		}
	}
</style>
