<script lang="ts">
	// The overview of a report: first whether the replay is in order, then its
	// figures, its tracks and where it comes from.
	import CircleCheck from "@lucide/svelte/icons/circle-check";
	import CircleX from "@lucide/svelte/icons/circle-x";
	import TriangleAlert from "@lucide/svelte/icons/triangle-alert";
	import { kindColor, totals, trackName, verdictOf } from "#lib/analysis.ts";
	import { getReportContext, plural } from "#lib/components/report/index.ts";
	import DataTable from "#lib/components/ui/table/DataTable.svelte";
	import { createDataTableState, type DataTableColumn } from "#lib/components/ui/table/index.ts";
	import { bytes, count, duration, percent } from "#lib/format.ts";
	import type { TrackReport } from "#lib/model.ts";

	const open = getReportContext();

	const report = $derived(open());
	const verdict = $derived(verdictOf(report));
	const sums = $derived(totals(report));
	const findings = $derived(report.verification.findings);

	const headline = $derived.by(() => {
		const { state, errors, warnings } = verdict;
		const checked = `${count(report.verification.files)} files checked`;
		if (state === "unplayable") {
			const unknown = report.requirements.unknownRequiredFeatures;
			const why = unknown.length
				? `It requires features this version does not know: ${unknown.join(", ")}.`
				: "Its format is newer than this version reads.";
			return { title: "This replay cannot be played", text: why };
		}
		if (state === "damaged") {
			const also = warnings ? ` and ${plural(warnings, "warning")}` : "";
			return {
				title: `This replay has ${plural(errors, "error")}${also}`,
				text: `Playback may stop where files are damaged. ${checked}.`
			};
		}
		if (state === "warnings") {
			return { title: `This replay can be played, with ${plural(warnings, "warning")}`, text: `${checked}.` };
		}
		return { title: "This replay is intact and can be played", text: `${checked}, no findings.` };
	});

	const facts = $derived([
		{ label: "Duration", value: duration(report.replay.durationNanos), note: "" },
		{ label: "Frames", value: count(sums.frames), note: `in ${plural(report.tracks.length, "track")}` },
		{ label: "Stored", value: bytes(report.replay.storedBytes), note: `of ${bytes(sums.payloadBytes)} payload` },
		{ label: "Segments", value: count(sums.segments), note: `${count(report.verification.checkpoints)} checkpoints` },
		{ label: "Peak per tick", value: count(sums.peakFramesPerTick), note: "frames" }
	]);

	const columns: DataTableColumn<TrackReport>[] = [
		{ id: "track", label: "Track", getValue: trackName, sort: "text", cell: trackCell },
		{ id: "kind", label: "Kind", getValue: (track) => track.kind, sort: "text" },
		{ id: "frames", label: "Frames", align: "end", getValue: (t) => t.frames, sort: "number", cell: framesCell },
		{ id: "payload", label: "Payload", align: "end", getValue: (t) => t.payloadBytes, sort: "number", cell: payloadCell },
		{ id: "stored", label: "Stored", align: "end", getValue: (t) => t.storedBytes, sort: "number", cell: storedCell },
		{ id: "segments", label: "Segments", align: "end", getValue: (t) => t.segments.length, sort: "number" },
		{ id: "peak", label: "Peak / tick", align: "end", getValue: (t) => t.peakFramesPerTick, sort: "number", cell: peakCell }
	];

	let tracks = $state(createDataTableState({ sorting: { columnId: "frames", direction: "descending" }, pageSize: 25 }));

	const LABELS: Record<string, string> = {
		framework: "Framework",
		adapterId: "Adapter",
		protocolVersion: "Protocol",
		payloadVersion: "Payload version",
		minecraftVersion: "Minecraft",
		server: "Server",
		java: "Java",
		os: "OS"
	};
	/** `maxSegmentBytes` -> `Max segment`; the unit stands with the value. */
	function words(key: string) {
		if (LABELS[key]) return LABELS[key];
		const spaced = key
			.replace(/([A-Z])/g, " $1")
			.replace(/ (Nanos|Bytes)$/, "")
			.toLowerCase();
		return spaced.charAt(0).toUpperCase() + spaced.slice(1);
	}
	const measured = (key: string, value: number) =>
		key.endsWith("Bytes") ? bytes(value) : key.endsWith("Nanos") ? duration(value) : count(value);

	type Entry = { term: string; value: string | number; record?: boolean };

	const compatibility = $derived<Entry[]>([
		{ term: "Adapter", value: report.requirements.adapterId ?? "–", record: true },
		{ term: "Protocol", value: report.requirements.protocolVersion ?? "–" },
		{ term: "Payload version", value: report.requirements.payloadVersion ?? "–" },
		{ term: "Container format", value: report.replay.format },
		{
			term: "Features",
			value:
				[...report.replay.requiredFeatures.map((f) => `${f} (required)`), ...report.replay.optionalFeatures].join(", ") ||
				"none"
		}
	]);

	const environment = $derived<Entry[]>(
		Object.entries(report.recording?.environment ?? {})
			.filter(([key]) => key !== "registryFingerprint")
			.map(([key, value]) => ({ term: words(key), value, record: String(value).includes(":") && key !== "server" }))
	);

	const health = $derived.by<Entry[]>(() => {
		const entries: Entry[] = Object.entries(report.recording?.limits ?? {}).map(([key, value]) => ({
			term: words(key),
			value: measured(key, value)
		}));
		const seen = report.recording?.health;
		if (!seen) return entries;
		return [
			...entries,
			{ term: "Queue peak", value: `${bytes(seen.queuePeakBytes ?? 0)} of ${bytes(seen.queueLimitBytes ?? 0)}` },
			{ term: "Out of scope", value: count(seen.outOfScope ?? 0) },
			{ term: "Copies merged", value: count(seen.recipientCopiesMerged ?? 0) }
		];
	});
</script>

{#snippet trackCell(track: TrackReport)}
	<span data-track-kind style:--kind={kindColor(track.kind)}>{trackName(track)}</span>
{/snippet}
{#snippet framesCell(track: TrackReport)}{count(track.frames)}{/snippet}
{#snippet payloadCell(track: TrackReport)}{bytes(track.payloadBytes)}{/snippet}
{#snippet storedCell(track: TrackReport)}{bytes(track.storedBytes)}{/snippet}
{#snippet peakCell(track: TrackReport)}{count(track.peakFramesPerTick)}{/snippet}

{#snippet list(title: string, entries: Entry[], empty: string)}
	<section>
		<h2>{title}</h2>
		{#if entries.length}
			<dl data-entries>
				{#each entries as entry (entry.term)}
					<div>
						<dt>{entry.term}</dt>
						<dd data-record={entry.record ? "" : undefined}>{entry.value}</dd>
					</div>
				{/each}
			</dl>
		{:else}
			<p data-empty>{empty}</p>
		{/if}
	</section>
{/snippet}

<div data-overview>
	<div data-verdict={verdict.state}>
		{#if verdict.state === "intact"}
			<CircleCheck size={22} aria-hidden="true" />
		{:else if verdict.state === "warnings"}
			<TriangleAlert size={22} aria-hidden="true" />
		{:else}
			<CircleX size={22} aria-hidden="true" />
		{/if}
		<div>
			<h1>{headline.title}</h1>
			<p>{headline.text}</p>
		</div>
	</div>

	{#if findings.length}
		<section>
			<h2>Findings</h2>
			<ul data-findings>
				{#each findings as finding, index (index)}
					<li data-severity={finding.severity}>
						{#if finding.severity === "ERROR"}
							<CircleX size={15} aria-hidden="true" /><strong>Error</strong>
						{:else}
							<TriangleAlert size={15} aria-hidden="true" /><strong>Warning</strong>
						{/if}
						<code>{finding.path}</code>
						<span>{finding.message}</span>
					</li>
				{/each}
			</ul>
		</section>
	{/if}

	<dl data-facts>
		{#each facts as fact (fact.label)}
			<div>
				<dt>{fact.label}</dt>
				<dd>{fact.value}</dd>
				<dd data-note>{fact.note}</dd>
			</div>
		{/each}
	</dl>

	<section data-tracks>
		<h2>Tracks</h2>
		<DataTable
			label="Tracks"
			data={report.tracks}
			{columns}
			getRowId={(track) => String(track.id)}
			bind:state={tracks}
			searchable={false}
			pageSizeOptions={[]}
		/>
	</section>

	<div data-origin>
		{@render list("Compatibility", compatibility, "")}
		{@render list("Recorded on", environment, "This replay was recorded without diagnostics.")}
		{@render list("Limits and health", health, "This replay was recorded without diagnostics.")}
	</div>
</div>

<style>
	[data-overview] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 32px;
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

	[data-verdict] {
		--tone: var(--healthy);
		--tone-ink: var(--healthy-text);
		display: flex;
		gap: 12px;
		border-left: 3px solid var(--tone);
		padding: 2px 0 2px 14px;
	}

	[data-verdict="warnings"] {
		--tone: var(--warning);
		--tone-ink: var(--warning);
	}

	[data-verdict="damaged"],
	[data-verdict="unplayable"] {
		--tone: var(--failure);
		--tone-ink: var(--failure-text);
	}

	[data-verdict] > :global(svg) {
		flex: none;
		color: var(--tone-ink);
	}

	[data-verdict] p {
		margin: 4px 0 0;
		color: var(--ink-muted);
		overflow-wrap: anywhere;
	}

	[data-findings] {
		margin: 0;
		padding: 0;
		list-style: none;
	}

	[data-findings] li {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 10px;
		border-top: 1px solid var(--line);
		padding: 9px 0;
		color: var(--ink-secondary);
		font-size: 0.875rem;
	}

	[data-findings] li > :global(svg),
	[data-findings] strong {
		color: var(--warning);
	}

	[data-findings] li[data-severity="ERROR"] > :global(svg),
	[data-findings] li[data-severity="ERROR"] strong {
		color: var(--failure-text);
	}

	[data-findings] code {
		font: 0.8125rem var(--font-mono);
		overflow-wrap: anywhere;
	}

	[data-facts] {
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		margin: 0;
		border-bottom: 1px solid var(--line);
	}

	[data-facts] > div {
		min-width: 0;
		border-top: 1px solid var(--line);
		padding: 12px 14px 12px 0;
	}

	[data-facts] dt,
	[data-facts] [data-note] {
		color: var(--ink-muted);
		font-size: 0.8125rem;
	}

	[data-facts] dd {
		margin: 4px 0 0;
		font: 500 1.25rem/1.2 var(--font-display);
		font-variant-numeric: tabular-nums;
		overflow-wrap: anywhere;
	}

	[data-facts] [data-note] {
		margin-top: 2px;
		font: 0.75rem var(--font-sans);
	}

	[data-track-kind]::before {
		display: inline-block;
		width: 8px;
		height: 8px;
		margin-inline-end: 8px;
		border-radius: 2px;
		background: var(--kind);
		content: "";
		vertical-align: 1px;
	}

	[data-origin] {
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		gap: 28px;
	}

	[data-entries] {
		margin: 0;
		font-size: 0.8125rem;
	}

	[data-entries] > div {
		display: flex;
		justify-content: space-between;
		gap: 14px;
		border-top: 1px solid var(--line);
		padding: 7px 0;
	}

	[data-entries] dt {
		color: var(--ink-muted);
	}

	[data-entries] dd {
		min-width: 0;
		margin: 0;
		text-align: right;
		overflow-wrap: anywhere;
	}

	[data-entries] [data-record] {
		font-family: var(--font-mono);
	}

	[data-empty] {
		margin: 0;
		color: var(--ink-muted);
	}

	/* On a phone the table keeps the track, its frames and what they take. */
	@media (max-width: 40rem) {
		[data-tracks] :global(tr > :nth-child(2)),
		[data-tracks] :global(tr > :nth-child(4)),
		[data-tracks] :global(tr > :nth-child(6)),
		[data-tracks] :global(tr > :nth-child(7)) {
			display: none;
		}

		[data-tracks] :global(td:first-child) {
			white-space: normal;
			overflow-wrap: anywhere;
		}
	}

	@media (min-width: 40rem) {
		[data-facts] {
			grid-template-columns: repeat(5, minmax(0, 1fr));
		}

		[data-facts] > div {
			border-left: 1px solid var(--line);
			padding-inline: 14px;
		}

		[data-facts] > div:first-child {
			border-left: 0;
			padding-left: 0;
		}
	}

	@media (min-width: 60rem) {
		[data-origin] {
			grid-template-columns: repeat(3, minmax(0, 1fr));
		}
	}
</style>
