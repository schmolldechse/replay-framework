<script lang="ts">
	// What one packet carries. Every value is copied by a press on it.
	import Button from "#lib/components/ui/Button.svelte";
	import { InputControl, InputRoot } from "#lib/components/ui/input/index.ts";
	import Label from "#lib/components/ui/Label.svelte";
	import { TabsList, TabsPanel, TabsRoot, TabsTrigger } from "#lib/components/ui/tabs/index.ts";
	import { TooltipArrow, TooltipContent, TooltipRoot } from "#lib/components/ui/tooltip/index.ts";
	import { bytes, count } from "#lib/format.ts";
	import type { PacketDetail } from "#lib/generated/inspector.ts";
	import { search } from "#lib/inspect/fields.ts";
	import { precise } from "#lib/inspect/time.ts";
	import { Copier } from "./copier.svelte.ts";
	import CopyValue from "./CopyValue.svelte";
	import FieldTree from "./FieldTree.svelte";
	import HexView from "./HexView.svelte";

	let { detail, tab, onTabChange }: { detail: PacketDetail; tab: string; onTabChange: (tab: string) => void } = $props();

	const id = $props.id();
	const copier = new Copier();
	let triggerId = $state<string>();
	let query = $state("");
	let json = $state<"copied" | "failed">();

	const packet = $derived(detail.summary);
	const found = $derived(detail.fields ? search(detail.fields, query) : undefined);
	const answer = $derived(copier.answer?.id === triggerId ? copier.answer : undefined);

	const meta = $derived([
		{ label: "Packet", value: packet.name },
		{ label: "Time", value: precise(packet.elapsedNanos) },
		{ label: "Tick", value: String(packet.serverTick), shown: count(packet.serverTick) },
		{ label: "Number", value: String(packet.sequence), shown: count(packet.sequence) },
		{ label: "Type ID", value: String(packet.packetId) },
		{ label: "Disposition", value: packet.disposition },
		{ label: "Payload", value: String(packet.payloadBytes), shown: bytes(packet.payloadBytes) },
		{ label: "World", value: detail.world },
		{ label: "Track", value: String(packet.ref.track) },
		{ label: "Segment", value: String(packet.ref.segment) },
		{ label: "Frame", value: String(packet.ref.frame) }
	]);

	async function copyAll() {
		try {
			await navigator.clipboard.writeText(JSON.stringify(detail, null, 2));
			json = "copied";
		} catch {
			json = "failed";
		}
	}
</script>

<div data-packet-detail>
	<dl>
		{#each meta as entry (entry.label)}
			{#if entry.value !== undefined}
				<div>
					<dt>{entry.label}</dt>
					<dd>
						<CopyValue value={entry.value} shown={entry.shown} {copier} />
					</dd>
				</div>
			{/if}
		{/each}
	</dl>

	<TabsRoot value={tab} onValueChange={onTabChange}>
		<div data-toolbar>
			<TabsList aria-label="Contents of the packet">
				<TabsTrigger value="fields">Fields</TabsTrigger>
				<TabsTrigger value="bytes">Bytes</TabsTrigger>
			</TabsList>
			<Button size="small" onclick={copyAll} title="Copies this packet, which may hold chat, inventories or UUIDs">
				{json === "copied" ? "Copied" : json === "failed" ? "Copying failed" : "Copy as JSON"}
			</Button>
		</div>

		<TabsPanel value="fields">
			{#if detail.fields}
				<div data-search>
					<InputRoot>
						<Label for="{id}-search">Search fields</Label>
						<InputControl id="{id}-search" type="search" value={query} onValueChange={(next) => (query = String(next ?? ""))} />
					</InputRoot>
				</div>
				{#if found}
					{#key query}
						<FieldTree field={found} {copier} expand={!!query.trim()} />
					{/key}
				{:else}
					<p>No field matches.</p>
				{/if}
			{:else}
				<p>This packet is not decoded: {detail.undecoded ?? "no reason given"}. Its bytes are shown under Bytes.</p>
			{/if}
		</TabsPanel>
		<TabsPanel value="bytes">
			<HexView payload={detail.payload} truncated={detail.payloadTruncated} total={packet.payloadBytes} />
		</TabsPanel>
	</TabsRoot>

	<TooltipRoot tether={copier.tether} bind:triggerId delayDuration={300} disableCloseOnTriggerClick>
		<TooltipContent>
			{answer ? (answer.copied ? "Copied" : "Copying failed") : "Click to copy"}
			<TooltipArrow />
		</TooltipContent>
	</TooltipRoot>
	<!-- Said aloud too, and there where no tooltip is: on touch screens. -->
	<span data-announce role="status">
		{copier.answer ? (copier.answer.copied ? "Copied" : "Copying failed") : ""}
	</span>
</div>

<style>
	[data-packet-detail] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 12px;
	}

	dl {
		display: flex;
		flex-wrap: wrap;
		gap: 8px 24px;
		margin: 0;
	}

	dl > div {
		min-width: 0;
	}

	dt {
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	dd {
		margin: 0;
		font: 0.8125rem/1.6 var(--font-mono);
		overflow-wrap: anywhere;
	}

	[data-toolbar] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
	}

	[data-search] {
		max-width: 22rem;
		margin: 8px 0;
	}

	p {
		margin: 8px 0;
	}

	[data-announce] {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}
</style>
