<script lang="ts">
	// The packet types of a report: what the recording consists of and what
	// makes it large. Count and bytes stand side by side, because the types that
	// come most often are rarely the ones that take the room.
	import { tick } from "svelte";
	import { packetParts, packets, trackName, type PacketRow } from "#lib/analysis.ts";
	import { getReportContext, plural } from "#lib/components/report/index.ts";
	import {
		SelectContent,
		SelectItem,
		SelectLabel,
		SelectRoot,
		SelectTrigger,
		SelectValue,
		SelectViewport
	} from "#lib/components/ui/select/index.ts";
	import { deriveModel, prepareRows } from "#lib/components/ui/table/data-table-model.ts";
	import { createDataTableState, DataTable, type DataTableColumn } from "#lib/components/ui/table/index.ts";
	import { bytes, compact, count, share, shortName } from "#lib/format.ts";

	/** The types a bar shows one by one; the others are one part together. */
	const PARTS = 10;
	const ALL = "all";

	const open = getReportContext();

	let trackId = $state(ALL);
	/** Chosen by a click; pointing at another type shows that one while it lasts. */
	let pinned = $state<string>();
	let pointed = $state<string>();
	let table = $state(createDataTableState({ sorting: { columnId: "bytes", direction: "descending" }, pageSize: 25 }));
	let list: HTMLElement | undefined = $state();

	const report = $derived(open());
	const tracks = $derived(report.tracks.filter((track) => track.packets.length > 0).toSorted((a, b) => b.frames - a.frames));
	// Several subjects of one type have the same name: their track tells them apart.
	const options = $derived.by(() => {
		const named = tracks.map((track) => ({
			value: String(track.id),
			label: `${trackName(track)}${track.kind === "replay:block_state" ? " (block state)" : ""}`
		}));
		const taken = (label: string) => named.filter((option) => option.label === label).length > 1;
		return [
			{ value: ALL, label: "All tracks" },
			...named.map((option) => (taken(option.label) ? { ...option, label: `${option.label} · track ${option.value}` } : option))
		];
	});
	const rows = $derived(
		packets(trackId === ALL ? report.tracks : report.tracks.filter((track) => String(track.id) === trackId), "payloadBytes")
	);
	const byBytes = $derived(packetParts(rows, "payloadBytes", PARTS));
	const byCount = $derived(packetParts(rows, "frames", PARTS));
	const active = $derived(pointed ?? pinned);
	const marked = $derived(rows.find((row) => row.name === active));
	const largestBytes = $derived(byBytes.parts[0]?.payloadBytes ?? 0);
	const largestCount = $derived(byCount.parts[0]?.frames ?? 0);

	const headline = $derived.by(() => {
		const large = byBytes.parts[0];
		const often = byCount.parts[0];
		if (!large || !often) return "No packets";
		const room = share(large.payloadBytes, byBytes.total);
		const times = share(often.frames, byCount.total);
		if (large.name === often.name) return `${shortName(large.name)} is ${room} of the bytes and ${times} of the packets`;
		return `${shortName(large.name)} takes ${room} of the bytes, ${shortName(often.name)} is ${times} of the packets`;
	});

	const bars = $derived([
		{ label: "Packets", text: count(byCount.total), measure: "frames" as const, ...byCount },
		{ label: "Bytes", text: bytes(byBytes.total), measure: "payloadBytes" as const, ...byBytes }
	]);

	const columns: DataTableColumn<PacketRow>[] = [
		{ id: "name", label: "Packet", valueKind: "record", getValue: (p) => p.name, sort: "text", cell: nameCell },
		{ id: "count", label: "Count", getValue: (p) => p.frames, sort: "number", searchable: false, cell: countCell },
		{ id: "bytes", label: "Bytes", getValue: (p) => p.payloadBytes, sort: "number", searchable: false, cell: bytesCell },
		{
			id: "average",
			label: "Average size",
			align: "end",
			getValue: (p) => (p.frames ? p.payloadBytes / p.frames : 0),
			sort: "number",
			searchable: false,
			cell: averageCell
		}
	];

	function pin(name: string) {
		pinned = pinned === name ? undefined : name;
		pointed = undefined;
	}

	/** A part of a bar also brings the row of its type into view. */
	async function show(name: string) {
		pin(name);
		if (!pinned) return;
		// A search may hide the row: then it goes.
		if (!name.toLowerCase().includes(table.query.trim().toLowerCase())) table = { ...table, query: "" };
		const sorted = deriveModel(
			prepareRows(rows, columns, (row) => row.name),
			columns,
			{ ...table, page: 1, pageSize: Math.max(rows.length, 1) },
			true
		).visible;
		const index = sorted.findIndex((entry) => entry.id === name);
		table = { ...table, page: Math.floor(Math.max(index, 0) / table.pageSize) + 1 };
		await tick();
		list?.querySelector(`[data-row-id="${CSS.escape(name)}"]`)?.scrollIntoView({ block: "nearest" });
	}

	const rowOf = (event: Event) => (event.target as Element).closest<HTMLElement>("tr[data-row-id]")?.dataset.rowId;

	// A tap would leave the type pointed at, so only a mouse or a pen points. And
	// only when it moves: a page that scrolls under it must not take over.
	function point(event: PointerEvent) {
		if (event.pointerType !== "touch") pointed = rowOf(event);
	}

	/** The whole row is as good as the name in it, which is the button. */
	function pickRow(event: MouseEvent) {
		const name = rowOf(event);
		if (name && !(event.target as Element).closest("button")) pin(name);
	}
</script>

{#snippet nameCell(packet: PacketRow)}
	{@const name = shortName(packet.name)}
	<!-- A name that has to wrap does so after an underscore. -->
	<button type="button" data-name aria-pressed={pinned === packet.name} onclick={() => pin(packet.name)}>
		<span data-namespace>
			{packet.name.slice(0, packet.name.length - name.length)}
		</span>{#each name.split("_") as word, index (index)}{index ? "_" : ""}<wbr />{word}{/each}
	</button>
{/snippet}

{#snippet meter(value: number, largest: number, total: number, text: string, brief: string)}
	<span data-meter>
		<span data-track aria-hidden="true"><span style:width="{largest ? (100 * value) / largest : 0}%"></span></span>
		<span data-value><span data-full>{text}</span><span data-brief>{brief}</span></span>
		<span data-share>{share(value, total)}</span>
	</span>
{/snippet}

{#snippet countCell(packet: PacketRow)}
	{@render meter(packet.frames, largestCount, byCount.total, count(packet.frames), compact(packet.frames))}
{/snippet}
{#snippet bytesCell(packet: PacketRow)}
	{@render meter(packet.payloadBytes, largestBytes, byBytes.total, bytes(packet.payloadBytes), bytes(packet.payloadBytes))}
{/snippet}
{#snippet averageCell(packet: PacketRow)}{bytes(packet.frames ? packet.payloadBytes / packet.frames : 0)}{/snippet}

<div data-packets>
	<header>
		<h1>{headline}</h1>
		<p>
			{plural(rows.length, "packet type")} · {count(byCount.total)} packets · {bytes(byBytes.total)} of payload
		</p>
	</header>

	{#if tracks.length === 0}
		<p data-empty>This replay holds no packets.</p>
	{:else}
		<div data-bars>
			{#each bars as bar (bar.measure)}
				<section>
					<h2><span>{bar.label}</span><span>{bar.text}</span></h2>
					<div data-bar>
						{#each bar.parts as part (part.name)}
							{@const text = share(part[bar.measure], bar.total)}
							<!-- The table names every type: the parts are no tab stops. -->
							<button
								type="button"
								tabindex="-1"
								aria-pressed={pinned === part.name}
								aria-label="{part.name}, {text} of the {bar.label.toLowerCase()}"
								title="{part.name}: {text}"
								data-active={active === part.name ? "" : undefined}
								style:flex-grow={part[bar.measure]}
								onclick={() => show(part.name)}
								onpointerenter={(event) => event.pointerType !== "touch" && (pointed = part.name)}
								onpointerleave={() => (pointed = undefined)}
							>
								<span>{shortName(part.name)} {text}</span>
							</button>
						{/each}
						{#if bar.rest}
							<span data-rest style:flex-grow={bar.rest} title="Other types: {share(bar.rest, bar.total)}"></span>
						{/if}
					</div>
				</section>
			{/each}
			<p data-marked aria-live="polite">
				{#if marked}
					<code>{marked.name}</code>: {share(marked.frames, byCount.total)} of the packets, {share(
						marked.payloadBytes,
						byBytes.total
					)} of the bytes
				{:else}
					<span data-fine>Point at a part or a row to find a type in both bars.</span>
					<span data-coarse>Tap a part or a row to find a type in both bars.</span>
				{/if}
			</p>
		</div>

		<!-- Pointer events only add to what the buttons in the table do. -->
		<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
		<div data-table bind:this={list} onpointermove={point} onpointerleave={() => (pointed = undefined)} onclick={pickRow}>
			<DataTable label="Packet types" data={rows} {columns} getRowId={(p) => p.name} bind:state={table} markedRowId={active}>
				{#snippet actions()}
					<div data-track-select>
						<SelectRoot type="single" items={options} bind:value={trackId}>
							<SelectLabel>Track</SelectLabel>
							<SelectTrigger><SelectValue /></SelectTrigger>
							<SelectContent>
								<SelectViewport>
									{#each options as option (option.value)}
										<SelectItem value={option.value} label={option.label}>{option.label}</SelectItem>
									{/each}
								</SelectViewport>
							</SelectContent>
						</SelectRoot>
					</div>
				{/snippet}
			</DataTable>
		</div>
	{/if}
</div>

<style>
	[data-packets] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 24px;
	}

	h1 {
		margin: 0;
		font-size: 1.375rem;
		font-weight: 500;
		line-height: 1.25;
		overflow-wrap: anywhere;
		text-wrap: balance;
	}

	header p,
	[data-empty] {
		margin: 4px 0 0;
		color: var(--ink-muted);
	}

	[data-bars] {
		display: grid;
		min-width: 0;
		gap: 14px;
	}

	h2 {
		display: flex;
		justify-content: space-between;
		margin: 0 0 6px;
		color: var(--ink-secondary);
		font-size: 0.8125rem;
	}

	[data-bar] {
		display: flex;
		height: 26px;
		gap: 2px;
		overflow: hidden;
		border-radius: 4px;
	}

	[data-bar] button,
	[data-rest] {
		min-width: 2px;
		flex-basis: 0;
		flex-shrink: 1;
		border: 0;
		padding: 0;
	}

	/* A part labels itself where its own width has room for it. */
	[data-bar] button {
		container-type: inline-size;
		overflow: hidden;
		background: var(--line-control);
		color: var(--ink);
		font-size: 0.6875rem;
		font-weight: 600;
		text-align: start;
		white-space: nowrap;
		cursor: pointer;
	}

	[data-bar] button:nth-child(even) {
		background: var(--line-strong);
	}

	[data-bar] button[data-active] {
		background: var(--accent);
		color: var(--ink-on-accent);
	}

	[data-bar] button span {
		display: none;
		padding-inline: 8px;
	}

	@container (min-width: 10.5rem) {
		[data-bar] button span {
			display: inline;
		}
	}

	[data-rest] {
		background: var(--line);
	}

	[data-marked] {
		min-height: 1.5em;
		margin: 0;
		color: var(--ink-secondary);
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}

	[data-coarse],
	[data-brief] {
		display: none;
	}

	@media (pointer: coarse) {
		[data-fine] {
			display: none;
		}

		[data-coarse] {
			display: inline;
		}
	}

	[data-table] {
		min-width: 0;
	}

	[data-table] :global(tr[data-row-id]) {
		cursor: pointer;
	}

	[data-track-select] {
		width: 16rem;
		max-width: 100%;
	}

	[data-name] {
		border: 0;
		background: none;
		padding: 0;
		color: inherit;
		font: inherit;
		text-align: start;
		overflow-wrap: anywhere;
		cursor: pointer;
	}

	[data-meter] {
		display: grid;
		grid-template-columns: minmax(3rem, 1fr) 5.5em 3.5em;
		gap: 8px;
		align-items: center;
		font-variant-numeric: tabular-nums;
	}

	[data-track] {
		height: 8px;
		overflow: hidden;
		border-radius: 2px;
		background: var(--line);
	}

	[data-track] span {
		display: block;
		min-width: 2px;
		height: 100%;
		background: var(--accent);
	}

	[data-value],
	[data-share] {
		text-align: end;
	}

	[data-share] {
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	/* On a phone the namespace, the shares and the average go. */
	@media (max-width: 40rem) {
		[data-table] :global(tr > :nth-child(4)),
		[data-namespace],
		[data-share],
		[data-full] {
			display: none;
		}

		[data-brief] {
			display: inline;
		}

		[data-table] :global(td:first-child) {
			white-space: normal;
		}

		[data-table] :global([data-data-table-actions]),
		[data-track-select] {
			width: 100%;
		}

		[data-meter] {
			grid-template-columns: minmax(3.5rem, 1fr);
			gap: 2px;
		}
	}

	@media (forced-colors: active) {
		[data-bar] button,
		[data-track] span {
			background: CanvasText;
		}

		[data-bar] button[data-active] {
			background: Highlight;
		}
	}
</style>
