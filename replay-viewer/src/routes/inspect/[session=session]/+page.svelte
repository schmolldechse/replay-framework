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
	import {
		TableBody,
		TableCell,
		TableHead,
		TableHeader,
		TableRoot,
		TableRow,
		TableViewport
	} from "#lib/components/ui/table/index.ts";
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
	let log = $state<HTMLElement>();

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
	const columns = $derived(narrow.current ? 3 : 5);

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

	// Arrow keys walk the log; an unfolded packet goes along.
	async function keys(event: KeyboardEvent, index: number) {
		if (event.key === "Escape") return void (unfolded = undefined);
		const step = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0;
		const next = browse.rows[index + step];
		if (!step || !next) return;
		event.preventDefault();
		if (unfolded) unfold(next.ref);
		await tick();
		const button = log?.querySelectorAll<HTMLElement>("[data-packet]")[index + step];
		button?.focus({ preventScroll: true });
		button?.scrollIntoView({ block: "nearest" });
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

				<div data-log bind:this={log}>
					<TableViewport aria-label="Packets">
						<TableRoot>
							<TableHeader>
								<TableRow>
									<TableHead>Time</TableHead>
									{#if !narrow.current}<TableHead align="end">Tick</TableHead>{/if}
									<TableHead data-column="packet">Packet</TableHead>
									{#if !narrow.current}<TableHead>Disposition</TableHead>{/if}
									<TableHead align="end">Size</TableHead>
								</TableRow>
							</TableHeader>
							<TableBody>
								{#each browse.rows as packet, index (`${packet.ref.track}/${packet.ref.segment}/${packet.ref.frame}`)}
									{@const open = sameRef(unfolded, packet.ref)}
									<TableRow selected={open} onclick={(event) => pick(event, packet)}>
										<TableCell valueKind="record">{precise(packet.elapsedNanos)}</TableCell>
										{#if !narrow.current}<TableCell align="end">{count(packet.serverTick)}</TableCell>{/if}
										<TableCell valueKind="record" data-column="packet">
											<button
												type="button"
												data-packet
												aria-expanded={open}
												onclick={() => toggle(packet.ref)}
												onkeydown={(event) => keys(event, index)}
											>
												{shortName(packet.name)}
											</button>
										</TableCell>
										{#if !narrow.current}<TableCell>{packet.disposition ?? "-"}</TableCell>{/if}
										<TableCell align="end">{bytes(packet.payloadBytes)}</TableCell>
									</TableRow>
									{#if open}
										<tr data-unfolded>
											<td colspan={columns}>
												<!-- Its width is the table's, never the other way round. -->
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
											</td>
										</tr>
									{/if}
								{/each}
							</TableBody>
						</TableRoot>
					</TableViewport>

					<div data-foot role="status">
						{#if browse.status === "loading"}
							<span>Searching{reached ? `, ${reached}` : ""}</span>
							<Button onclick={() => controller.browser.stop()}>Stop</Button>
						{:else if browse.status === "failed"}
							<span data-problem>{browse.error}</span>
							{#if !ended}<Button onclick={() => controller.browser.more()}>Try again</Button>{/if}
						{:else if browse.status === "paused"}
							<span>{browse.rows.length ? "No further packet" : "No packet"} found up to {reached || "here"}.</span>
							{#if !ended && browse.next}<Button onclick={() => controller.browser.more()}>Search further</Button>{/if}
						{:else if browse.status === "more"}
							<span>{count(browse.rows.length)} packets, up to {reached}</span>
							{#if !ended}<Button onclick={() => controller.browser.more()}>Load more</Button>{/if}
						{:else if browse.status === "full"}
							<span>The list holds {count(browse.rows.length)} packets. Narrow the time range or the types to see others.</span>
						{:else if browse.status === "done"}
							<span>
								{browse.rows.length
									? `${count(browse.rows.length)} packets, end of the track.`
									: "No packet matches this filter."}
							</span>
						{/if}
					</div>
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

	/* The column of the packet takes what the others leave. */
	[data-log] :global(:is(th, td)) {
		width: 1%;
	}

	[data-log] :global([data-column="packet"]) {
		width: auto;
	}

	[data-log] :global(tbody tr[data-component="table-row"]) {
		cursor: pointer;
	}

	[data-packet] {
		border: 0;
		background: none;
		padding: 4px 0;
		color: inherit;
		font: inherit;
		text-align: start;
		cursor: pointer;
	}

	[data-unfolded] td {
		border-bottom: 1px solid var(--line-strong);
		background: var(--surface-raised);
		padding: 0;
	}

	[data-unfolded] td > div {
		contain: inline-size;
		border-left: 3px solid var(--accent);
		padding: 12px 16px 16px;
	}

	[data-foot] {
		display: flex;
		min-height: 52px;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 12px;
		background: var(--surface-raised);
		padding: 8px 12px;
		color: var(--ink-muted);
	}

	@media (max-width: 40rem) {
		/* A long name takes two lines rather than widening the log. */
		[data-packet] {
			white-space: normal;
			overflow-wrap: anywhere;
		}

		[data-log] :global(:is(th, td)) {
			padding-inline: 8px;
		}

		[data-unfolded] td {
			padding: 0;
		}
	}

	@media (pointer: coarse) {
		[data-packet] {
			min-height: 36px;
		}
	}
</style>
