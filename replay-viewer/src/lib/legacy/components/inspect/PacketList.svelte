<script lang="ts">
	import { bytes, count, shortName } from "#lib/format.ts";
	import type { InspectedTrack, PacketRef } from "#lib/generated/inspector.ts";
	import { type BrowseState, sameRef } from "#lib/inspect/browse.ts";
	import { precise } from "#lib/inspect/time.ts";

	let {
		browse,
		track,
		disabled,
		onselect,
		onmore,
		onstop
	}: {
		browse: BrowseState;
		track?: InspectedTrack;
		/** Nothing more can be asked for. */
		disabled: boolean;
		onselect: (ref: PacketRef) => void;
		onmore: () => void;
		onstop: () => void;
	} = $props();

	const reached = $derived(browse.next && track ? `segment ${count(browse.next.segment)} of ${count(track.segments)}` : "");

	let body = $state<HTMLTableSectionElement>();

	// Arrow keys walk the list.
	function keys(event: KeyboardEvent, index: number) {
		const step = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0;
		const row = browse.rows[index + step];
		if (!step || !row) return;
		event.preventDefault();
		body?.querySelectorAll("button")[index + step]?.focus();
		if (!disabled) onselect(row.ref);
	}
</script>

<div class="scroll">
	<table>
		<thead>
			<tr><th class="num">Time</th><th class="num">Tick</th><th>Packet</th><th>Disposition</th><th class="num">Size</th></tr>
		</thead>
		<tbody bind:this={body}>
			{#each browse.rows as packet, index (`${packet.ref.segment}/${packet.ref.frame}`)}
				<tr class:selected={sameRef(browse.selected, packet.ref)} onclick={() => !disabled && onselect(packet.ref)}>
					<td class="num">{precise(packet.elapsedNanos)}</td>
					<td class="num">{count(packet.serverTick)}</td>
					<td>
						<button
							type="button"
							class="mono"
							aria-pressed={sameRef(browse.selected, packet.ref)}
							onkeydown={(event) => keys(event, index)}
						>
							{shortName(packet.name)}
						</button>
					</td>
					<td class="secondary">{packet.disposition ?? "–"}</td>
					<td class="num">{bytes(packet.payloadBytes)}</td>
				</tr>
			{/each}
		</tbody>
	</table>
</div>

<div class="foot" role="status">
	{#if browse.status === "loading"}
		<span class="muted">Searching{reached ? `, ${reached}` : ""} ...</span>
		<button class="button" type="button" onclick={onstop}>Stop</button>
	{:else if browse.status === "failed"}
		<span class="problem">{browse.error}</span>
		{#if !disabled}<button class="button" type="button" onclick={onmore}>Try again</button>{/if}
	{:else if browse.status === "paused"}
		<span class="muted">{browse.rows.length ? "No further packet" : "No packet"} found up to {reached || "here"}.</span>
		{#if !disabled && browse.next}<button class="button" type="button" onclick={onmore}>Search further</button>{/if}
	{:else if browse.status === "more"}
		<span class="muted">{count(browse.rows.length)} packets, up to {reached}</span>
		{#if !disabled}<button class="button" type="button" onclick={onmore}>Load more</button>{/if}
	{:else if browse.status === "full"}
		<span class="muted">
			The list holds {count(browse.rows.length)} packets. Narrow the time range or the types to see others.
		</span>
	{:else if browse.status === "done"}
		<span class="muted">
			{browse.rows.length ? `${count(browse.rows.length)} packets, end of the track.` : "No packet matches this filter."}
		</span>
	{/if}
</div>

<style>
	.scroll {
		overflow: auto;
		max-height: calc(100vh - 340px);
		min-height: 160px;
	}
	table {
		width: 100%;
		border-collapse: collapse;
		font-size: 13px;
	}
	th,
	td {
		padding: 6px 10px;
		text-align: left;
		border-bottom: 1px solid var(--grid);
		white-space: nowrap;
	}
	th {
		font-weight: 500;
		color: var(--ink-secondary);
		position: sticky;
		top: 0;
		background: var(--surface-raised);
	}
	th.num,
	td.num {
		text-align: right;
		font-variant-numeric: tabular-nums;
	}
	tbody tr {
		cursor: pointer;
	}
	tbody tr:hover {
		background: var(--surface-hover);
	}
	tbody tr.selected {
		background: var(--surface-selected);
	}
	td button {
		all: unset;
		cursor: pointer;
		font-family: var(--font-mono);
		font-size: 12.5px;
	}
	td button:focus-visible {
		outline: 2px solid var(--accent);
		outline-offset: 2px;
	}
	.foot {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
		padding: 12px 16px;
		min-height: 58px;
	}
	.problem {
		color: var(--failure-text);
	}
</style>
