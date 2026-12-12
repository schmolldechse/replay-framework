<script lang="ts">
	// The markers of a replay: an overview of their times to select and move them,
	// and a list in order of time. The fields of the selected one are the tree
	// every other value of the editor uses.
	import Plus from "@lucide/svelte/icons/plus";
	import X from "@lucide/svelte/icons/x";
	import type { SvelteSet } from "svelte/reactivity";
	import Button from "#lib/components/ui/Button.svelte";
	import { SelectContent, SelectItem, SelectRoot, SelectTrigger, SelectViewport } from "#lib/components/ui/select/index.ts";
	import type { Row } from "#lib/edit/form.ts";
	import { clock, colour, duration, itemShape, kinds, MAX_MARKERS, type Marker, markers, seconds } from "#lib/edit/markers.ts";
	import { type Shape, variant } from "#lib/edit/shape.ts";
	import type { Path, Value } from "#lib/edit/value.ts";
	import { InputRoot, InputTextarea } from "#lib/components/ui/input/index.ts";
	import { parse, write } from "#lib/edit/value.ts";
	import ValueTree from "./ValueTree.svelte";

	let {
		row,
		open,
		disabled,
		onchange
	}: {
		row: Row;
		/** The unfolded parts of the trees. */
		open: SvelteSet<string>;
		disabled: boolean;
		/** Replaces the part at a path, or takes it out when `next` is undefined. */
		onchange: (path: Path, next: Value | undefined) => void;
	} = $props();

	const id = $props.id();

	const all = $derived(markers(row));
	const item = $derived(itemShape(row) as Shape);
	const registered = $derived(kinds(row));
	const present = $derived([...new Set(all.map((marker) => marker.kind))].sort());

	let selected = $state<number | undefined>();
	let filter = $state("");
	/** The range of the overview while a marker is dragged, so that it does not move under the pointer. */
	let frozen = $state<number | undefined>();

	const visible = $derived(
		all
			.filter((marker) => filter === "" || marker.kind === filter)
			.toSorted((a, b) => (a.at ?? Infinity) - (b.at ?? Infinity) || a.index - b.index)
	);
	const range = $derived(frozen ?? Math.max(60, Math.ceil(Math.max(0, ...all.map((marker) => marker.at ?? 0)) / 10) * 10));
	const wrong = (marker: Marker) => row.problems.some((entry) => entry.path[0] === marker.index);
	const known = (marker: Marker) => registered.includes(marker.kind);
	const place = (marker: Marker) => (marker.at === undefined ? undefined : `${(marker.at / range) * 100}%`);
	const name = (marker: Marker) =>
		`Marker ${marker.index + 1}, ${marker.at === undefined ? "no valid time" : clock(marker.at)}, ${marker.kind}`;

	let strip = $state<HTMLDivElement>();

	/** A drag ended on a dot: the click that follows it does not select. */
	let dragged = false;

	function move(marker: Marker, to: number, step = 0.001) {
		onchange([marker.index, "at"], duration(Math.round(Math.min(range, Math.max(0, to)) / step) * step));
	}

	function drag(event: PointerEvent, marker: Marker) {
		if (disabled || event.button !== 0) return;
		selected = marker.index;
		(event.currentTarget as HTMLElement).focus();
		dragged = false;
		frozen = range;
		(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
	}

	function dragging(event: PointerEvent, marker: Marker) {
		if (frozen === undefined || !strip) return;
		const box = strip.getBoundingClientRect();
		dragged = true;
		// A tenth of a second: finer is for the field.
		move(marker, ((event.clientX - box.left) / box.width) * frozen, 0.1);
	}

	function press(event: KeyboardEvent, marker: Marker) {
		if (disabled || marker.at === undefined) return;
		const step = event.shiftKey ? 10 : 1;
		if (event.key === "ArrowLeft" || event.key === "ArrowRight") {
			event.preventDefault();
			move(marker, marker.at + (event.key === "ArrowLeft" ? -step : step));
		}
	}

	function add(kind: string) {
		if (item.kind !== "union" || !Array.isArray(row.value)) return;
		const start = selected === undefined ? undefined : all[selected]?.at;
		const created = variant(item, kind, row.known) as Map<string, Value>;
		created.set("at", duration(start ?? 0));
		const index = row.value.length;
		onchange([index], created);
		filter = "";
		selected = index;
	}

	/** The JSON text of a marker of an unknown kind while it does not read as a marker. */
	let raw = $state<{ index: number; text: string } | undefined>();

	function edit(marker: Marker, text: string) {
		raw = { index: marker.index, text };
		const next = parse(text);
		if (next instanceof Map && typeof next.get("type") === "string") onchange([marker.index], next);
	}

	const invalid = (marker: Marker) => {
		if (raw?.index !== marker.index) return undefined;
		const next = parse(raw.text);
		return next instanceof Map && typeof next.get("type") === "string"
			? undefined
			: 'Not applied: a marker is a JSON object with a text in "type". The text is dropped when you leave the field.';
	};

	function remove(marker: Marker) {
		onchange([marker.index], undefined);
		selected = undefined;
	}
</script>

<div data-markers>
	<div data-toolbar>
		<span data-count role="status">
			{all.length}
			{all.length === 1 ? "marker" : "markers"}
			{#if filter !== ""}· {visible.length} of kind {filter}{/if}
		</span>
		{#if present.length > 1}
			<SelectRoot
				type="single"
				value={filter}
				onValueChange={(next) => (filter = String(next))}
				items={[{ value: "", label: "All kinds" }, ...present.map((kind) => ({ value: kind, label: kind }))]}
			>
				<SelectTrigger aria-label="Show markers of a kind">
					{#snippet child({ props })}
						<Button size="small" {...props}>{filter === "" ? "All kinds" : filter}</Button>
					{/snippet}
				</SelectTrigger>
				<SelectContent align="end" matchTriggerWidth={false}>
					<SelectViewport>
						<SelectItem value="" label="All kinds">All kinds</SelectItem>
						{#each present as kind (kind)}
							<SelectItem value={kind} label={kind}><span data-record>{kind}</span></SelectItem>
						{/each}
					</SelectViewport>
				</SelectContent>
			</SelectRoot>
		{/if}
		<SelectRoot
			type="single"
			value=""
			onValueChange={(next) => add(String(next))}
			items={registered.map((kind) => ({ value: kind, label: kind }))}
			disabled={disabled || all.length >= MAX_MARKERS}
		>
			<SelectTrigger aria-label="Add a marker">
				{#snippet child({ props })}
					<Button size="small" {...props}><Plus aria-hidden="true" />Add marker</Button>
				{/snippet}
			</SelectTrigger>
			<SelectContent align="end" matchTriggerWidth={false}>
				<SelectViewport>
					{#each registered as kind (kind)}
						<SelectItem value={kind} label={kind}><span data-record>{kind}</span></SelectItem>
					{/each}
				</SelectViewport>
			</SelectContent>
		</SelectRoot>
	</div>

	{#if all.length === 0}
		<p data-empty>This replay has no markers. Add one, or have a plugin set them while it records.</p>
	{:else}
		<div data-overview>
			<div bind:this={strip} data-strip role="group" aria-label="Times of the markers. Arrow keys move the selected one.">
				{#each visible as marker (marker.index)}
					{@const left = place(marker)}
					{#if left !== undefined}
						<button
							type="button"
							data-dot
							data-selected={selected === marker.index ? "" : undefined}
							data-wrong={wrong(marker) ? "" : undefined}
							style:left
							style:--mark={colour(marker.style)}
							aria-label={name(marker)}
							aria-pressed={selected === marker.index}
							{disabled}
							onclick={() => {
								if (dragged) dragged = false;
								else selected = selected === marker.index ? undefined : marker.index;
							}}
							onpointerdown={(event) => drag(event, marker)}
							onpointermove={(event) => dragging(event, marker)}
							onpointerup={() => (frozen = undefined)}
							onpointercancel={() => (frozen = undefined)}
							onkeydown={(event) => press(event, marker)}
						></button>
					{/if}
				{/each}
			</div>
			<div data-axis aria-hidden="true"><span>0:00</span><span>{clock(range).replace(/\.000$/, "")}</span></div>
		</div>

		<table aria-label="Markers in order of time">
			<thead>
				<tr>
					<th scope="col" data-number>Time</th>
					<th scope="col">Kind</th>
					<th scope="col">Style</th>
					<th scope="col">Data</th>
					<th scope="col"><span class="sr-only">Remove</span></th>
				</tr>
			</thead>
			<tbody>
				{#each visible as marker (marker.index)}
					{@const unfolded = selected === marker.index}
					<tr data-selected={unfolded ? "" : undefined}>
						<td data-number>
							<button
								type="button"
								data-pick
								aria-expanded={unfolded}
								aria-controls="{id}-{marker.index}"
								aria-label={name(marker)}
								onclick={() => (selected = unfolded ? undefined : marker.index)}
							>
								{marker.at === undefined ? "not a time" : clock(marker.at)}
							</button>
						</td>
						<td data-nowrap><span data-kind data-unknown={known(marker) ? undefined : ""}>{marker.kind}</span></td>
						<td data-nowrap>
							<span data-swatch style:--mark={colour(marker.style)} aria-hidden="true"></span>
							<span data-style>
								{#if marker.style}<span data-record>{marker.style}</span>{:else}<span data-muted>default</span>{/if}
							</span>
						</td>
						<td data-muted data-data title={marker.detail}>
							{#if wrong(marker)}
								<span data-problem>needs attention</span>
							{:else if !known(marker)}
								kind not registered; edit as JSON
							{:else}
								{marker.detail || "no data"}
							{/if}
						</td>
						<td data-remove>
							<Button size="icon" variant="text" aria-label="Remove {name(marker)}" {disabled} onclick={() => remove(marker)}>
								<X aria-hidden="true" />
							</Button>
						</td>
					</tr>
					{#if unfolded && Array.isArray(row.value)}
						<tr data-fields id="{id}-{marker.index}">
							<td colspan="5">
								{#if known(marker)}
									<ValueTree
										{row}
										shape={item}
										value={row.value[marker.index]!}
										path={[marker.index]}
										{open}
										{disabled}
										{onchange}
									/>
								{:else}
									<p data-hint>
										No plugin registers the kind <span data-record>{marker.kind}</span> here, so its fields are shown as JSON. It
										can still be moved and removed.
									</p>
									<InputRoot invalid={invalid(marker) !== undefined} readonly={disabled}>
										<InputTextarea
											aria-label="Marker {marker.index + 1} as JSON"
											data-value-kind="record"
											rows={6}
											spellcheck={false}
											value={raw?.index === marker.index ? raw.text : write(row.value[marker.index]!, "  ")}
											onValueChange={(next) => edit(marker, next)}
											onblur={() => (raw = undefined)}
										/>
									</InputRoot>
									{#if invalid(marker)}<p data-problem role="alert">{invalid(marker)}</p>{/if}
								{/if}
							</td>
						</tr>
					{/if}
				{/each}
			</tbody>
		</table>
		{#if visible.length === 0}<p data-empty>No marker of this kind.</p>{/if}
	{/if}
</div>

<style>
	[data-markers] {
		container-type: inline-size;
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 12px;
	}

	[data-toolbar] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: flex-end;
		gap: 8px;
	}

	[data-count] {
		margin-inline-end: auto;
		color: var(--ink-secondary);
		font-size: 0.8125rem;
		font-variant-numeric: tabular-nums;
	}

	[data-overview] {
		display: grid;
		gap: 4px;
		padding: 0 8px;
	}

	[data-strip] {
		position: relative;
		height: 36px;
		border: 1px solid var(--line);
		border-radius: var(--radius-control);
		background: var(--surface-sunken);
		touch-action: none;
	}

	[data-strip]::before {
		position: absolute;
		inset: 50% 0 auto;
		height: 4px;
		translate: 0 -50%;
		background: var(--line-strong);
		content: "";
	}

	[data-dot] {
		position: absolute;
		top: 50%;
		width: 14px;
		height: 14px;
		translate: -50% -50%;
		border: 1px solid #000;
		border-radius: 50%;
		background: var(--mark);
		padding: 0;
		cursor: grab;
	}

	[data-dot]:active {
		cursor: grabbing;
	}

	[data-dot][data-selected] {
		z-index: 1;
		box-shadow:
			0 0 0 2px var(--surface-sunken),
			0 0 0 4px var(--accent);
	}

	[data-dot][data-wrong] {
		border-color: var(--failure-text);
	}

	[data-dot]:disabled {
		cursor: default;
	}

	[data-axis] {
		display: flex;
		justify-content: space-between;
		color: var(--ink-muted);
		font-family: var(--font-mono);
		font-size: 0.75rem;
	}

	table {
		width: 100%;
		border-collapse: collapse;
		font-size: 0.875rem;
	}

	th {
		border-bottom: 1px solid var(--line-strong);
		padding: 6px 8px;
		color: var(--ink-muted);
		font-size: 0.75rem;
		font-weight: 600;
		text-align: start;
	}

	td {
		border-bottom: 1px solid var(--line);
		padding: 4px 8px;
		vertical-align: middle;
		overflow-wrap: anywhere;
	}

	tr[data-selected] > td {
		background: var(--surface-selected);
	}

	tr[data-selected] > td:first-child {
		box-shadow: inset 3px 0 0 var(--accent);
	}

	[data-fields] > td {
		padding: 8px 0 12px 8px;
	}

	/* A narrow place has room for the time, the kind and a colour, not for the rest. */
	@container (max-width: 36rem) {
		th:nth-child(4),
		td[data-data],
		[data-style] {
			display: none;
		}
	}

	[data-nowrap] {
		white-space: nowrap;
	}

	[data-data] {
		max-width: 0;
		width: 100%;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	[data-number] {
		text-align: end;
		font-variant-numeric: tabular-nums;
		white-space: nowrap;
	}

	[data-pick] {
		min-height: 32px;
		border: 0;
		background: none;
		padding: 0 4px;
		color: var(--ink);
		font-family: var(--font-mono);
		font-size: 0.8125rem;
		cursor: pointer;
	}

	[data-pick]:hover {
		color: var(--accent-hover);
	}

	[data-kind],
	[data-record] {
		font-family: var(--font-mono);
		font-size: 0.8125rem;
	}

	[data-kind][data-unknown] {
		color: var(--warning);
	}

	[data-swatch] {
		display: inline-block;
		width: 10px;
		height: 10px;
		margin-inline-end: 6px;
		border: 1px solid #000;
		border-radius: 50%;
		background: var(--mark);
		vertical-align: -1px;
	}

	[data-muted] {
		color: var(--ink-muted);
	}

	[data-problem] {
		color: var(--failure-text);
	}

	[data-remove] {
		width: 40px;
		text-align: end;
	}

	[data-hint] {
		margin: 0 0 8px;
		color: var(--ink-muted);
		font-size: 0.8125rem;
	}

	[data-empty] {
		margin: 0;
		color: var(--ink-muted);
		font-size: 0.875rem;
	}
</style>
