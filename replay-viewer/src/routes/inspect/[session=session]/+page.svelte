<script lang="ts">
	// Looking through the packets of a replay on a running server: a filter, a
	// log of the packets it matches, and a packet unfolded where it stands.
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import RotateCcw from "@lucide/svelte/icons/rotate-ccw";
	import TriangleAlert from "@lucide/svelte/icons/triangle-alert";
	import { onDestroy, tick, untrack } from "svelte";
	import { MediaQuery } from "svelte/reactivity";
	import { page } from "$app/state";
	import PacketDetail from "#lib/components/inspect/PacketDetail.svelte";
	import PacketFilter from "#lib/components/inspect/PacketFilter.svelte";
	import { AppShell, ShellFile, ShellStatus } from "#lib/components/shell/index.ts";
	import Button from "#lib/components/ui/Button.svelte";
	import { Skeleton } from "#lib/components/ui/skeleton/index.ts";
	import { VirtualList } from "#lib/components/ui/virtual-list/index.ts";
	import { bytes, count, shortName } from "#lib/format.ts";
	import type { PacketRef, PacketSummary } from "#lib/generated/inspector.ts";
	import { type BrowseState, type Filter, sameRef } from "#lib/inspect/browse.ts";
	import { InspectorClient } from "#lib/inspect/client.ts";
	import { InspectionController, type InspectionState } from "#lib/inspect/controller.ts";
	import { precise } from "#lib/inspect/time.ts";
	import { keyOf } from "#lib/link.ts";
	import { relayUrl } from "#lib/session/link.ts";
	import type { PageProps } from "./$types";

	let { params }: PageProps = $props();

	let inspection = $state.raw<InspectionState>({ phase: "connecting" });
	let browse = $state.raw<BrowseState>({ rows: [], status: "idle", detailLoading: false });
	/** The packet that is unfolded. */
	let unfolded = $state.raw<PacketRef>();
	let tab = $state("fields");
	let list = $state<ReturnType<typeof VirtualList>>();

	const narrow = new MediaQuery("max-width: 40rem");

	// The layout renders the page anew for another link, so this one is read once.
	const link = untrack(() => ({ session: params.session, key: keyOf(page.url.hash) ?? "" }));
	const controller = new InspectionController(
		() => InspectorClient.connect(link, { url: relayUrl(location.href, link.session) }),
		(state) => (inspection = state),
		(state) => (browse = state)
	);
	void controller.connect();
	onDestroy(() => controller.close());

	const overview = $derived(inspection.overview);
	const ended = $derived(inspection.phase === "ended");
	const track = $derived(overview?.tracks.find((entry) => entry.id === browse.filter?.track));
	const reached = $derived(browse.next && track ? `segment ${count(browse.next.segment)} of ${count(track.segments)}` : "");
	const columns = $derived(narrow.current ? "7.5rem minmax(0, 1fr) 4.5rem" : "8rem 6rem minmax(0, 1fr) 8rem 5rem");
	const rowKey = (index: number) => {
		const ref = browse.rows[index]!.ref;
		return `${ref.track}/${ref.segment}/${ref.frame}`;
	};

	const status = $derived(
		inspection.phase === "open"
			? { variant: "success" as const, label: "Connected" }
			: inspection.phase === "ended"
				? { variant: "warning" as const, label: "Ended" }
				: { variant: "neutral" as const, label: "Connecting" }
	);

	function apply(filter: Filter) {
		unfolded = undefined;
		void controller.browser.apply(filter);
	}

	/** Unfolds a packet; a session that has ended can only show the one it has read. */
	function unfold(ref: PacketRef) {
		const read = sameRef(browse.selected, ref) && !browse.detailError;
		if (!read) {
			if (ended) return;
			void controller.browser.select(ref);
		}
		unfolded = ref;
	}

	const toggle = (ref: PacketRef) => (sameRef(unfolded, ref) ? (unfolded = undefined) : unfold(ref));

	/** Anywhere on a row is as good as the name in it, which is the button. */
	function pick(event: MouseEvent, packet: PacketSummary) {
		if (!(event.target as Element).closest("button")) toggle(packet.ref);
	}

	// Arrow keys walk the log; an unfolded packet goes along. The next row may not be
	// rendered yet, so the list scrolls to it first.
	async function keys(event: KeyboardEvent, index: number) {
		if (event.key === "Escape") return void (unfolded = undefined);
		const step = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0;
		const next = browse.rows[index + step];
		if (!step || !next) return;
		event.preventDefault();
		if (unfolded) unfold(next.ref);
		list?.scrollToIndex(index + step);
		await tick();
		list
			?.itemElement(index + step)
			?.querySelector<HTMLElement>("[data-packet]")
			?.focus({ preventScroll: true });
	}

	/** The list loads on by itself while a page was full; a pause or a failure is for the buttons below it. */
	function onEnd() {
		if (browse.status === "more") void controller.browser.more();
	}
</script>

{#snippet context()}
	{#if overview}
		<ShellFile kind="replay" value={overview.replayId} short={overview.replayId.slice(0, 8)} />
	{/if}
	<ShellStatus variant={status.variant} label={status.label} />
{/snippet}

<AppShell area="Inspector" width="wide" {context}>
	<div data-inspector>
		<h1>Packet inspector</h1>

		{#if inspection.phase === "connecting" && !overview}
			<p data-muted role="status">Connecting to the server</p>
		{:else if ended}
			<div data-banner role="alert">
				<CircleAlert size={18} aria-hidden="true" />
				<span>{inspection.message}{overview ? " What was loaded stays here." : ""}</span>
				{#if inspection.end === "CONNECTION_LOST"}
					<Button onclick={() => controller.connect()}><RotateCcw aria-hidden="true" />Reconnect</Button>
				{/if}
			</div>
		{/if}

		{#if overview}
			{#if overview.decodingUnavailable}
				<div data-banner>
					<TriangleAlert size={18} aria-hidden="true" />
					<span>Fields are not shown: {overview.decodingUnavailable}.</span>
				</div>
			{/if}

			{#if !overview.tracks.some((entry) => entry.segments > 0)}
				<p data-muted>This replay holds no packets.</p>
			{:else if browse.filter}
				<PacketFilter {overview} filter={browse.filter} disabled={ended} onapply={apply} />

				<div data-log>
					<VirtualList
						bind:this={list}
						label="Packets"
						role="table"
						listRole="rowgroup"
						itemRole="none"
						count={browse.rows.length}
						estimateSize={narrow.current ? 44 : 38}
						getItemKey={rowKey}
						onEndReached={onEnd}
						aria-rowcount={browse.rows.length}
						class="log"
					>
						{#snippet header()}
							<div role="row" data-head style:grid-template-columns={columns}>
								<span role="columnheader">Time</span>
								{#if !narrow.current}<span role="columnheader" data-end>Tick</span>{/if}
								<span role="columnheader">Packet</span>
								{#if !narrow.current}<span role="columnheader">Disposition</span>{/if}
								<span role="columnheader" data-end>Size</span>
							</div>
						{/snippet}
						{#snippet item({ index })}
							{@const packet = browse.rows[index]!}
							{@const open = sameRef(unfolded, packet.ref)}
							<!-- svelte-ignore a11y_click_events_have_key_events, a11y_interactive_supports_focus, a11y_no_static_element_interactions: the name in the row is the button for the keyboard -->
							<div
								role="row"
								data-row
								data-open={open ? "" : undefined}
								style:grid-template-columns={columns}
								onclick={(event) => pick(event, packet)}
							>
								<span role="cell" data-record>{precise(packet.elapsedNanos)}</span>
								{#if !narrow.current}<span role="cell" data-end>{count(packet.serverTick)}</span>{/if}
								<span role="cell" data-record data-column="packet">
									<button
										type="button"
										data-packet
										aria-expanded={open}
										onclick={() => toggle(packet.ref)}
										onkeydown={(event) => keys(event, index)}
									>
										{shortName(packet.name)}
									</button>
								</span>
								{#if !narrow.current}<span role="cell">{packet.disposition ?? "-"}</span>{/if}
								<span role="cell" data-end>{bytes(packet.payloadBytes)}</span>
							</div>
							{#if open}
								<div role="row" data-unfolded>
									<div role="cell">
										<!-- Its width is the log's, never the other way round. -->
										<div>
											{#if browse.detail}
												{#key browse.detail}
													<PacketDetail detail={browse.detail} {tab} onTabChange={(next) => (tab = next)} />
												{/key}
											{:else if browse.detailError}
												<p data-problem role="alert">{browse.detailError}</p>
											{:else}
												<p data-muted role="status">Reading the packet</p>
											{/if}
										</div>
									</div>
								</div>
							{/if}
						{/snippet}
						{#snippet footer()}
							{#if browse.status === "loading"}
								<div data-loading role="status" aria-label="Loading packets">
									{#each [0, 1, 2] as ghost (ghost)}
										<div data-row data-ghost style:grid-template-columns={columns}>
											<span><Skeleton width="4.5rem" height="0.75rem" /></span>
											{#if !narrow.current}<span data-end><Skeleton width="2.5rem" height="0.75rem" /></span>{/if}
											<span><Skeleton width="{9 + ghost * 3}rem" height="0.75rem" /></span>
											{#if !narrow.current}<span><Skeleton width="4rem" height="0.75rem" /></span>{/if}
											<span data-end><Skeleton width="2.5rem" height="0.75rem" /></span>
										</div>
									{/each}
								</div>
							{:else}
								<div data-foot role="status">
									{#if browse.status === "failed"}
										<span data-problem><CircleAlert aria-hidden="true" size={14} />{browse.error}</span>
										{#if !ended}<Button size="small" onclick={() => controller.browser.more()}>Try again</Button>{/if}
									{:else if browse.status === "paused"}
										<span>{browse.rows.length ? "No further packet" : "No packet"} found up to {reached || "here"}.</span>
										{#if !ended && browse.next}
											<Button size="small" onclick={() => controller.browser.more()}>Search further</Button>
										{/if}
									{:else if browse.status === "more"}
										<span data-muted>
											{count(browse.rows.length)}
											{browse.rows.length === 1 ? "packet" : "packets"}, up to {reached}
										</span>
									{:else if browse.status === "full"}
										<span>
											The list holds {count(browse.rows.length)} packets. Narrow the time range or the types to see others.
										</span>
									{:else if browse.status === "done"}
										<span>
											{browse.rows.length
												? `${count(browse.rows.length)} ${browse.rows.length === 1 ? "packet" : "packets"}, end of the track.`
												: "No packet matches this filter."}
										</span>
									{/if}
								</div>
							{/if}
						{/snippet}
					</VirtualList>
				</div>
			{/if}

			<p data-muted data-privacy>
				Packets hold what players saw, chat and inventories included. Anyone with this link can read them.
			</p>
		{/if}
	</div>
</AppShell>

<style>
	[data-inspector] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 16px;
	}

	/* The header says where one is. */
	h1 {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	p {
		margin: 0;
	}

	[data-muted] {
		color: var(--ink-muted);
	}

	[data-privacy] {
		font-size: 0.8125rem;
	}

	[data-problem] {
		color: var(--failure-text);
	}

	[data-banner] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 12px;
		border-left: 3px solid var(--warning);
		padding: 4px 0 4px 14px;
	}

	[data-banner] > :global(svg) {
		flex: none;
		color: var(--warning);
	}

	[data-banner] span {
		min-width: 0;
		flex: 1 1 14rem;
	}

	[data-log] {
		min-width: 0;
		overflow: hidden;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
	}

	/* A log that stops growing at a height of its own, so that the page does not grow with the packets. */
	[data-log] :global(.log) {
		max-height: clamp(24rem, 100dvh - 22rem, 56rem);
	}

	[data-head],
	[data-row] {
		display: grid;
		align-items: center;
		gap: 12px;
		padding-inline: 12px;
	}

	[data-head] {
		height: 34px;
		border-bottom: 1px solid var(--line-strong);
		color: var(--ink-muted);
		font-size: 0.75rem;
		font-weight: 600;
		white-space: nowrap;
	}

	[data-row] {
		min-height: 38px;
		border-bottom: 1px solid var(--line);
		cursor: pointer;
	}

	[data-row] > span {
		min-width: 0;
	}

	[data-row]:hover {
		background: var(--surface-hover);
	}

	[data-row][data-open],
	[data-row][data-open]:hover {
		background: var(--surface-selected);
	}

	[data-ghost] {
		cursor: default;
	}

	[data-ghost]:hover {
		background: none;
	}

	[data-end] {
		text-align: end;
		font-variant-numeric: tabular-nums;
	}

	[data-record] {
		font: 0.8125rem/1.4 var(--font-mono);
	}

	[data-packet] {
		border: 0;
		background: none;
		padding: 4px 0;
		color: inherit;
		font: inherit;
		text-align: start;
		cursor: pointer;
		overflow-wrap: anywhere;
	}

	[data-unfolded] > [role="cell"] {
		display: block;
		border-bottom: 1px solid var(--line-strong);
		background: var(--surface-raised);
	}

	[data-unfolded] > [role="cell"] > div {
		contain: inline-size;
		border-left: 3px solid var(--accent);
		padding: 12px 16px 16px;
	}

	/* The state of the list is its last line, scrolled with it. */
	[data-foot] {
		display: flex;
		min-height: 48px;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px 12px;
		padding: 8px 12px;
		color: var(--ink-secondary);
	}

	[data-foot] > :global(button:last-child) {
		margin-inline-start: auto;
	}

	[data-foot] [data-problem] {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}

	@media (max-width: 40rem) {
		[data-head],
		[data-row] {
			gap: 8px;
			padding-inline: 8px;
		}
	}

	@media (pointer: coarse) {
		[data-row] {
			min-height: 44px;
		}
	}
</style>
