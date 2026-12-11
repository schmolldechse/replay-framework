<script lang="ts">
	import { untrack } from "svelte";
	import { trackName } from "#lib/analysis.ts";
	import { count, shortName } from "#lib/format.ts";
	import type { InspectionOverview } from "#lib/generated/inspector.ts";
	import type { Filter } from "#lib/inspect/browse.ts";
	import { parsePosition, precise } from "#lib/inspect/time.ts";

	let {
		overview,
		filter,
		disabled,
		onapply
	}: {
		overview: InspectionOverview;
		filter?: Filter;
		disabled: boolean;
		onapply: (filter: Filter) => void;
	} = $props();

	const tracks = $derived(overview.tracks.filter((track) => track.segments > 0));

	// The form starts from the applied filter and is the user's afterwards.
	const applied = untrack(() => filter);
	let track = $state(applied?.track ?? untrack(() => overview.tracks.find((entry) => entry.segments > 0)?.id ?? 0));
	let chosen = $state<number[]>([...(applied?.packetIds ?? [])]);
	let from = $state(applied?.fromNanos === undefined ? "" : precise(applied.fromNanos));
	let to = $state(applied?.toNanos === undefined ? "" : precise(applied.toNanos));
	let query = $state("");

	const types = $derived(overview.packetTypes.filter((type) => type.name.includes(query.trim().toLowerCase())));
	const fromNanos = $derived(from.trim() ? parsePosition(from) : undefined);
	const toNanos = $derived(to.trim() ? parsePosition(to) : undefined);
	const problem = $derived(
		(from.trim() && fromNanos === undefined) || (to.trim() && toNanos === undefined)
			? "Positions look like 3:26, 3:26.050 or 90."
			: fromNanos !== undefined && toNanos !== undefined && toNanos < fromNanos
				? "The range ends before it starts."
				: undefined
	);

	function apply(event?: Event) {
		event?.preventDefault();
		if (problem || disabled) return;
		onapply({ track, packetIds: [...chosen], fromNanos, toNanos });
	}

	function reset() {
		chosen = [];
		from = "";
		to = "";
		query = "";
		apply();
	}

	const name = (id: number) => shortName(overview.packetTypes.find((type) => type.id === id)?.name ?? `#${id}`);
</script>

<form onsubmit={apply}>
	<label class="field">
		<span>Track</span>
		<select bind:value={track} onchange={() => apply()} {disabled}>
			{#each tracks as entry (entry.id)}
				<option value={entry.id}>{trackName(entry)} ({entry.kind})</option>
			{/each}
		</select>
	</label>

	<fieldset>
		<legend>Recording time</legend>
		<div class="range">
			<label><span>From</span><input type="text" bind:value={from} placeholder="0:00" inputmode="decimal" {disabled} /></label>
			<label>
				<span>To</span><input
					type="text"
					bind:value={to}
					placeholder={precise(overview.durationNanos)}
					inputmode="decimal"
					{disabled}
				/>
			</label>
		</div>
		{#if problem}<p class="problem" role="alert">{problem}</p>{/if}
	</fieldset>

	<fieldset>
		<legend>Packet types {chosen.length ? `(${count(chosen.length)} chosen)` : "(all)"}</legend>
		{#if chosen.length}
			<div class="chips">
				{#each chosen as id (id)}
					<button
						type="button"
						class="chip"
						aria-label={`Remove ${name(id)}`}
						onclick={() => (chosen = chosen.filter((other) => other !== id))}
					>
						{name(id)} <span aria-hidden="true">×</span>
					</button>
				{/each}
			</div>
		{/if}
		<input type="search" bind:value={query} placeholder="Search types" aria-label="Search packet types" />
		<div class="types">
			{#each types as type (type.id)}
				<label class="type">
					<input type="checkbox" value={type.id} bind:group={chosen} {disabled} />
					<span class="mono">{shortName(type.name)}</span>
				</label>
			{:else}
				<p class="muted">No type matches.</p>
			{/each}
		</div>
	</fieldset>

	<div class="buttons">
		<button class="button primary" type="submit" disabled={disabled || !!problem}>Show packets</button>
		<button class="button" type="button" onclick={reset} {disabled}>Reset</button>
	</div>
</form>

<style>
	form {
		display: flex;
		flex-direction: column;
		gap: 14px;
		min-width: 0;
	}
	.field {
		display: flex;
		flex-direction: column;
		gap: 4px;
	}
	.field > span,
	legend {
		font-weight: 600;
		font-size: 13px;
		padding: 0;
		margin-bottom: 4px;
	}
	select {
		width: 100%;
	}
	fieldset {
		border: 0;
		margin: 0;
		padding: 0;
		min-width: 0;
	}
	.range {
		display: grid;
		grid-template-columns: 1fr 1fr;
		gap: 8px;
	}
	.range label {
		display: flex;
		flex-direction: column;
		gap: 2px;
		font-size: 12px;
		color: var(--ink-muted);
	}
	input[type="text"],
	input[type="search"] {
		width: 100%;
		min-width: 0;
		font: inherit;
		color: var(--ink);
		background: var(--surface-raised);
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-control);
		padding: 5px 8px;
		min-height: 34px;
	}
	.problem {
		color: var(--failure-text);
		font-size: 13px;
		margin: 6px 0 0;
	}
	.chips {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
		margin-bottom: 8px;
	}
	.chip {
		border: 0;
		border-radius: 999px;
		background: var(--accent-subtle);
		color: var(--ink);
		font: 12px var(--font-mono);
		padding: 3px 10px;
		cursor: pointer;
	}
	.types {
		margin-top: 6px;
		max-height: 260px;
		overflow: auto;
		border: 1px solid var(--line);
		border-radius: var(--radius-control);
		padding: 4px;
	}
	.type {
		display: flex;
		align-items: center;
		gap: 8px;
		padding: 3px 6px;
		border-radius: 4px;
		cursor: pointer;
		overflow-wrap: anywhere;
	}
	.type:hover {
		background: var(--surface-hover);
	}
	.types p {
		margin: 6px;
	}
	.buttons {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}
	.button:disabled {
		opacity: 0.5;
		cursor: default;
	}
</style>
