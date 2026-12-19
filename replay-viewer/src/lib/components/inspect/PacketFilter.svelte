<script lang="ts">
	// Which packets are listed: the types in one searched field, and beside it
	// the track and the stretch of the recording. Every change applies at once.
	import Clock from "@lucide/svelte/icons/clock";
	import Layers from "@lucide/svelte/icons/layers";
	import Search from "@lucide/svelte/icons/search";
	import { trackName } from "#lib/analysis.ts";
	import Button from "#lib/components/ui/Button.svelte";
	import {
		ComboboxContent,
		ComboboxControl,
		ComboboxEmpty,
		ComboboxInput,
		ComboboxItem,
		ComboboxLabel,
		ComboboxRoot,
		ComboboxTokens,
		ComboboxViewport
	} from "#lib/components/ui/combobox/index.ts";
	import { DialogBody, DialogContent, DialogRoot, DialogTrigger } from "#lib/components/ui/dialog/index.ts";
	import { InputControl, InputError, InputRoot } from "#lib/components/ui/input/index.ts";
	import Label from "#lib/components/ui/Label.svelte";
	import { SelectContent, SelectItem, SelectRoot, SelectTrigger, SelectViewport } from "#lib/components/ui/select/index.ts";
	import { SliderRange, SliderRoot, SliderThumb, SliderThumbLabel } from "#lib/components/ui/slider/index.ts";
	import { clock, count, shortName } from "#lib/format.ts";
	import type { InspectionOverview } from "#lib/generated/inspector.ts";
	import type { Filter } from "#lib/inspect/browse.ts";
	import { parsePosition, precise } from "#lib/inspect/time.ts";

	let {
		overview,
		filter,
		disabled,
		onapply
	}: { overview: InspectionOverview; filter: Filter; disabled: boolean; onapply: (filter: Filter) => void } = $props();

	const MINUTE = 60e9;
	const KINDS: Record<string, string> = { GLOBAL: "Global", WORLD: "World", STATE: "State", BLOCK_STATE: "Block state" };

	const id = $props.id();

	const tracks = $derived(
		overview.tracks
			.filter((track) => track.segments > 0)
			.map((track) => ({
				value: String(track.id),
				label: trackName(track),
				detail: `${KINDS[track.kind] ?? track.kind} · ${count(track.segments)} ${track.segments === 1 ? "segment" : "segments"}`
			}))
	);
	const track = $derived(tracks.find((entry) => entry.value === String(filter.track))?.label ?? "Track");

	const types = $derived(overview.packetTypes.map((type) => ({ value: String(type.id), label: shortName(type.name) })));
	let query = $state("");
	const matches = $derived(types.filter((type) => type.label.includes(query.trim().toLowerCase())));
	const chosen = $derived(filter.packetIds.map(String));

	// The stretch: from the applied filter, and a draft while it is being changed.
	const duration = $derived(overview.durationNanos);
	const whole = $derived(filter.fromNanos === undefined && filter.toNanos === undefined);
	const from = $derived(filter.fromNanos ?? 0);
	const to = $derived(filter.toNanos ?? duration);
	const shown = (nanos: number) => (nanos % 1e9 ? precise(nanos) : clock(nanos));
	const range = $derived(whole ? "Whole recording" : `${clock(from)} – ${clock(to)}`);

	let thumbs = $derived([Math.min(from, duration) / 1e9, Math.min(to, duration) / 1e9]);
	let fromText = $derived(filter.fromNanos === undefined ? "" : shown(filter.fromNanos));
	let toText = $derived(filter.toNanos === undefined ? "" : shown(filter.toNanos));
	let problem = $state<string>();

	const nanosOf = (seconds: number) => Math.round(seconds * 1000) * 1e6;

	/** The ends of the recording are no limits: they are left out of the filter. */
	function stretch(start: number | undefined, end: number | undefined) {
		problem = undefined;
		onapply({
			...filter,
			fromNanos: start === undefined || start <= 0 ? undefined : start,
			toNanos: end === undefined || end >= Math.floor(duration / 1e6) * 1e6 ? undefined : end
		});
	}

	/** What was typed and not applied is gone when the popover is left. */
	function discard(open: boolean) {
		if (open || !problem) return;
		problem = undefined;
		fromText = filter.fromNanos === undefined ? "" : shown(filter.fromNanos);
		toText = filter.toNanos === undefined ? "" : shown(filter.toNanos);
	}

	function typed() {
		const start = fromText.trim() ? parsePosition(fromText) : undefined;
		const end = toText.trim() ? parsePosition(toText) : undefined;
		if ((fromText.trim() && start === undefined) || (toText.trim() && end === undefined)) {
			problem = "Positions look like 3:26, 3:26.050 or 90.";
		} else if (end !== undefined && end < (start ?? 0)) {
			problem = "The range ends before it starts.";
		} else {
			stretch(start, end);
		}
	}
</script>

<div data-packet-filter>
	<div data-types>
		<ComboboxRoot
			type="multiple"
			value={chosen}
			onValueChange={(next) => onapply({ ...filter, packetIds: (next as string[]).map(Number) })}
			bind:inputValue={query}
			items={types}
			{disabled}
		>
			<ComboboxLabel>Packet types</ComboboxLabel>
			<ComboboxControl>
				<Search size={16} aria-hidden="true" />
				<ComboboxTokens />
				<ComboboxInput placeholder={chosen.length ? "Add another type" : "Filter by packet type"} />
			</ComboboxControl>
			<ComboboxContent>
				<ComboboxViewport>
					{#each matches as type (type.value)}
						<ComboboxItem value={type.value} label={type.label}><span data-record>{type.label}</span></ComboboxItem>
					{/each}
				</ComboboxViewport>
				<ComboboxEmpty>No type matches.</ComboboxEmpty>
			</ComboboxContent>
		</ComboboxRoot>
	</div>

	<SelectRoot
		type="single"
		value={String(filter.track)}
		onValueChange={(next) => onapply({ ...filter, track: Number(next) })}
		items={tracks}
		allowDeselect={false}
		{disabled}
	>
		<SelectTrigger aria-label="Track: {track}">
			{#snippet child({ props })}
				<Button {...props}><Layers aria-hidden="true" /><span data-knob>{track}</span></Button>
			{/snippet}
		</SelectTrigger>
		<SelectContent align="end" matchTriggerWidth={false}>
			<SelectViewport>
				{#each tracks as entry (entry.value)}
					<SelectItem value={entry.value} label={entry.label}>
						<span data-option>
							<span data-record>{entry.label}</span>
							<span data-detail>{entry.detail}</span>
						</span>
					</SelectItem>
				{/each}
			</SelectViewport>
		</SelectContent>
	</SelectRoot>

	<DialogRoot modal={false} onOpenChange={discard}>
		<DialogTrigger {disabled} aria-label="Time: {range}">
			<Clock aria-hidden="true" /><span data-knob>{range}</span>
		</DialogTrigger>
		<DialogContent position="trigger" align="end" closeOnOutsidePointer aria-label="Time range">
			<DialogBody>
				<div data-time>
					<div data-slider>
						<SliderRoot
							type="multiple"
							max={duration / 1e9}
							step={duration > 20e9 ? 1 : 0.1}
							value={thumbs}
							onValueChange={(next) => (thumbs = next)}
							onValueCommit={([start = 0, end = 0]) => stretch(nanosOf(start), nanosOf(end))}
						>
							<SliderRange />
							{#each ["From", "To"] as name, index (name)}
								{@const position = clock(nanosOf(thumbs[index] ?? 0))}
								<SliderThumb {index} aria-label={name} aria-valuetext={position} />
								<SliderThumbLabel {index}>{position}</SliderThumbLabel>
							{/each}
						</SliderRoot>
					</div>

					<form
						onsubmit={(event) => {
							event.preventDefault();
							typed();
						}}
					>
						<InputRoot invalid={!!problem}>
							<Label for="{id}-from">From</Label>
							<InputControl
								id="{id}-from"
								data-value-kind="record"
								placeholder="0:00"
								value={fromText}
								onValueChange={(next) => (fromText = String(next ?? ""))}
								onchange={typed}
							/>
						</InputRoot>
						<InputRoot invalid={!!problem}>
							<Label for="{id}-to">To</Label>
							<InputControl
								id="{id}-to"
								data-value-kind="record"
								placeholder={clock(duration)}
								value={toText}
								onValueChange={(next) => (toText = String(next ?? ""))}
								onchange={typed}
							/>
						</InputRoot>
						<!-- Enter in either field applies. -->
						<button type="submit" tabindex="-1" aria-hidden="true">Apply</button>
					</form>
					{#if problem}<p role="alert">{problem}</p>{/if}

					{#if duration > MINUTE}
						<div data-quick>
							<Button size="small" aria-pressed={whole} onclick={() => stretch(undefined, undefined)}>Whole recording</Button>
							<Button size="small" onclick={() => stretch(undefined, MINUTE)}>First minute</Button>
							<Button size="small" onclick={() => stretch(duration - MINUTE, undefined)}>Last minute</Button>
						</div>
					{/if}
				</div>
			</DialogBody>
		</DialogContent>
	</DialogRoot>
</div>

<style>
	[data-packet-filter] {
		display: flex;
		min-width: 0;
		flex-wrap: wrap;
		align-items: flex-end;
		gap: 8px;
	}

	[data-types] {
		min-width: 0;
		flex: 1 1 20rem;
	}

	[data-record] {
		font-family: var(--font-mono);
		font-size: 0.8125rem;
	}

	[data-option] {
		display: grid;
		min-width: 0;
	}

	[data-detail] {
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	[data-knob] {
		max-width: 14rem;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	[data-time] {
		display: grid;
		gap: 12px;
	}

	/* Room for the value above a thumb, also at the ends. */
	[data-slider] {
		padding: 18px 12px 0;
	}

	form {
		display: grid;
		grid-template-columns: repeat(2, minmax(0, 1fr));
		gap: 8px;
	}

	form button {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
	}

	p {
		margin: 0;
		color: var(--failure-text);
		font-size: 0.8125rem;
	}

	[data-quick] {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}

	/* On a phone the two knobs share a line under the field. */
	@media (max-width: 40rem) {
		[data-types] {
			flex-basis: 100%;
		}

		[data-packet-filter] > :global(:not([data-types], dialog)) {
			min-width: 0;
			flex: 1 1 0;
		}

		[data-packet-filter] > :global([data-component="select"] > [data-component="button"]),
		[data-packet-filter] > :global([data-component="button"]) {
			width: 100%;
		}
	}
</style>
