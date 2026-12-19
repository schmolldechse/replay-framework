<script lang="ts">
	// The parts of a value that has some: properties, elements, entries. A part
	// with parts of its own unfolds in place.
	import ChevronRight from "@lucide/svelte/icons/chevron-right";
	import Plus from "@lucide/svelte/icons/plus";
	import X from "@lucide/svelte/icons/x";
	import type { SvelteSet } from "svelte/reactivity";
	import Button from "#lib/components/ui/Button.svelte";
	import { InputControl, InputRoot } from "#lib/components/ui/input/index.ts";
	import type { Row } from "#lib/edit/form.ts";
	import { branches, initial, parts, resolve, type Shape, summary, typeName, variant } from "#lib/edit/shape.ts";
	import { type Path, same, type Value, valueAt, write } from "#lib/edit/value.ts";
	import ValueInput from "./ValueInput.svelte";
	import ValueTree from "./ValueTree.svelte";

	let {
		row,
		shape,
		value,
		path,
		open,
		disabled,
		onchange
	}: {
		row: Row;
		shape: Shape;
		value: Value;
		/** From the value of the key to this one. */
		path: Path;
		/** The unfolded parts, by their key and path. */
		open: SvelteSet<string>;
		disabled: boolean;
		/** Replaces the part at a path, or takes it out when `next` is undefined. */
		onchange: (path: Path, next: Value | undefined) => void;
	} = $props();

	const id = (at: Path) => JSON.stringify([row.key, ...at]);
	const named = (at: Path) => [row.key, ...at].join(" ");

	const children = $derived(parts(shape, value, row.known));
	const problemAt = (at: Path) => row.problems.find((entry) => id(entry.path) === id(at))?.message;
	const wrongInside = (at: Path) => row.problems.some((entry) => id(entry.path.slice(0, at.length)) === id(at));
	const changed = (at: Path) => !same(valueAt(row.stored, at), valueAt(row.value, at));

	function add(segment: string | number, type: Shape) {
		const at = [...path, segment];
		open.add(id(at));
		onchange(at, initial(type, row.known));
	}

	/** The keys of a map that can still be added, when they are a fixed few. */
	const free = $derived.by(() => {
		if (shape.kind !== "map" || !(value instanceof Map)) return undefined;
		const keys = resolve(shape.keys, row.known);
		return keys.kind === "choice" ? keys.values.filter((key) => !value.has(key)) : undefined;
	});
	let entry = $state("");
</script>

<ul data-value-tree>
	{#each children as part (part.segment)}
		{@const at = [...path, part.segment]}
		{@const unfolds = part.value !== undefined && branches(part.shape)}
		{@const unfolded = unfolds && open.has(id(at))}
		{@const message = problemAt(at)}
		<li data-changed={changed(at) ? "" : undefined}>
			<div data-line>
				<div data-body>
					{#if unfolds}
						<button
							type="button"
							data-toggle
							aria-expanded={unfolded}
							onclick={() => (unfolded ? open.delete(id(at)) : open.add(id(at)))}
						>
							<ChevronRight size={14} aria-hidden="true" />
							<span data-name>{part.name}</span>
						</button>
						<span data-summary>
							{typeName(part.shape)} · {summary(part.shape, part.value!, row.known)}
							{#if wrongInside(at)}<span data-problem>needs attention</span>{/if}
						</span>
					{:else}
						<span data-name title={typeName(part.shape)}>{part.name}</span>
						<span data-input>
							{#if part.value === undefined}
								<Button size="small" variant="text" {disabled} onclick={() => add(part.segment, part.shape)}>
									<Plus aria-hidden="true" />Add {part.name}
								</Button>
							{:else if part.shape.kind === "any"}
								<span data-raw>{write(part.value)}</span>
							{:else}
								<ValueInput
									shape={part.shape}
									value={part.value}
									label={named(at)}
									invalid={message !== undefined}
									{disabled}
									onchange={(next) =>
										part.selects ? onchange(path, variant(part.selects, String(next), row.known)) : onchange(at, next)}
								/>
							{/if}
						</span>
					{/if}
				</div>
				{#if part.removable && part.value !== undefined}
					<span data-remove>
						<Button
							size="icon"
							variant="text"
							aria-label="Remove {named(at)}"
							{disabled}
							onclick={() => onchange(at, undefined)}
						>
							<X aria-hidden="true" />
						</Button>
					</span>
				{/if}
			</div>
			{#if message}<p data-problem role="alert">{message}</p>{/if}
			{#if unfolded}
				<ValueTree {row} shape={part.shape} value={part.value!} path={at} {open} {disabled} {onchange} />
			{/if}
		</li>
	{/each}

	{#if shape.kind === "list" && Array.isArray(value)}
		<li>
			<Button size="small" {disabled} onclick={() => add(value.length, resolve(shape.items, row.known))}>
				<Plus aria-hidden="true" />Add item
			</Button>
		</li>
	{:else if shape.kind === "map" && value instanceof Map}
		<li data-add-entry>
			{#if free}
				{#each free as key (key)}
					<Button size="small" {disabled} onclick={() => add(key, resolve(shape.values, row.known))}>
						<Plus aria-hidden="true" />Add {key}
					</Button>
				{/each}
			{:else}
				<InputRoot readonly={disabled}>
					<InputControl
						aria-label="Key of a new entry of {named(path)}"
						data-value-kind="record"
						placeholder="Key of a new entry"
						autocomplete="off"
						value={entry}
						onValueChange={(next) => (entry = String(next ?? ""))}
					/>
				</InputRoot>
				<Button
					size="small"
					disabled={disabled || !entry.trim() || value.has(entry.trim())}
					onclick={() => {
						add(entry.trim(), resolve(shape.values, row.known));
						entry = "";
					}}
				>
					<Plus aria-hidden="true" />Add entry
				</Button>
			{/if}
		</li>
	{/if}
</ul>

<style>
	ul {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 4px;
		margin: 0 0 0 4px;
		border-left: 1px solid var(--line);
		padding: 0 0 0 12px;
		list-style: none;
	}

	li {
		min-width: 0;
	}

	[data-line] {
		display: flex;
		min-width: 0;
		min-height: 36px;
		align-items: flex-start;
		gap: 4px;
	}

	/* Name and value wrap among themselves; removing stays at their side. */
	[data-body] {
		display: flex;
		min-width: 0;
		min-height: 36px;
		flex: 1;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 10px;
	}

	[data-name] {
		min-width: 5rem;
		font-family: var(--font-mono);
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}

	li[data-changed] > [data-line] [data-name] {
		color: var(--accent);
		font-weight: 600;
	}

	[data-toggle] {
		display: inline-flex;
		min-height: 32px;
		align-items: center;
		gap: 4px;
		border: 0;
		background: none;
		padding: 0;
		color: inherit;
		font: inherit;
		text-align: start;
		cursor: pointer;
	}

	[data-toggle] > :global(svg) {
		flex: none;
		color: var(--ink-muted);
	}

	[data-toggle][aria-expanded="true"] > :global(svg) {
		rotate: 90deg;
	}

	[data-summary] {
		min-width: 0;
		flex: 1 1 8rem;
		color: var(--ink-muted);
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}

	[data-input] {
		display: flex;
		min-width: 0;
		max-width: 26rem;
		flex: 1 1 11rem;
		flex-direction: column;
		align-items: flex-start;
	}

	[data-input] > :global(:is([data-component="input"], [data-component="select-trigger"])) {
		width: 100%;
	}

	[data-raw] {
		color: var(--ink-muted);
		font-family: var(--font-mono);
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}

	p {
		margin: 0;
	}

	[data-problem] {
		color: var(--failure-text);
		font-size: 0.8125rem;
	}

	[data-add-entry] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px;
	}
</style>
