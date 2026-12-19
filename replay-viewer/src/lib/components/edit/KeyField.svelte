<script lang="ts">
	// One registered key: its value as an input, as a tree, or as JSON.
	import type { SvelteSet } from "svelte/reactivity";
	import Button from "#lib/components/ui/Button.svelte";
	import { InputRoot, InputTextarea } from "#lib/components/ui/input/index.ts";
	import { type Form, removeValue, reset, type Row, setJson, setValue, toggleJson } from "#lib/edit/form.ts";
	import { branches, summary, typeName } from "#lib/edit/shape.ts";
	import { write } from "#lib/edit/value.ts";
	import FieldFrame from "./FieldFrame.svelte";
	import { isMarkerList } from "#lib/edit/markers.ts";
	import MarkerList from "./MarkerList.svelte";
	import ValueInput from "./ValueInput.svelte";
	import ValueTree from "./ValueTree.svelte";

	let {
		row,
		moved,
		open,
		disabled,
		onedit
	}: {
		row: Row;
		moved: boolean;
		open: SvelteSet<string>;
		disabled: boolean;
		onedit: (change: (form: Form) => Form) => void;
	} = $props();

	const tree = $derived(branches(row.shape));
	/** A problem of the whole value; those of its parts stand with the parts. */
	const problem = $derived(row.problems.find((entry) => !entry.path.length)?.message);
	const now = $derived.by(() => {
		if (!moved) return undefined;
		if (row.stored === undefined) return "no value";
		return branches(row.shape) ? summary(row.shape, row.stored, row.known) : write(row.stored);
	});
</script>

{#snippet actions()}
	{#if tree && !row.jsonOnly && row.value !== undefined}
		<Button
			size="small"
			variant="text"
			aria-label="Edit {row.key} as {row.json === undefined ? 'JSON' : 'fields'}"
			{disabled}
			onclick={() => onedit((form) => toggleJson(form, row.key))}
		>
			{row.json === undefined ? "JSON" : "Fields"}
		</Button>
	{/if}
	{#if row.removed}
		<Button size="small" variant="text" {disabled} onclick={() => onedit((form) => reset(form, row.key))}>Keep value</Button>
	{:else}
		{#if row.changed || moved}
			<Button
				size="small"
				variant="text"
				aria-label="Reset {row.key}"
				{disabled}
				onclick={() => onedit((form) => reset(form, row.key))}
			>
				Reset
			</Button>
		{/if}
		<Button
			size="small"
			variant="text"
			aria-label="Remove value of {row.key}"
			{disabled}
			onclick={() => onedit((form) => removeValue(form, row.key))}
		>
			Remove
		</Button>
	{/if}
{/snippet}

<FieldFrame name={row.key} type={typeName(row.shape)} changed={row.changed} {moved} {problem} {actions}>
	{#if row.removed}
		<p>The value will be removed.</p>
	{:else if row.json !== undefined}
		<InputRoot invalid={problem !== undefined} readonly={disabled}>
			<InputTextarea
				aria-label="{row.key} as JSON"
				data-value-kind="record"
				rows={Math.min(16, Math.max(3, row.json.split("\n").length))}
				spellcheck={false}
				value={row.json}
				onValueChange={(next) => onedit((form) => setJson(form, row.key, next))}
			/>
		</InputRoot>
	{:else if row.value !== undefined && isMarkerList(row)}
		<MarkerList {row} {open} {disabled} onchange={(path, next) => onedit((form) => setValue(form, row.key, path, next))} />
	{:else if row.value !== undefined && tree}
		<ValueTree
			{row}
			shape={row.shape}
			value={row.value}
			path={[]}
			{open}
			{disabled}
			onchange={(path, next) => onedit((form) => setValue(form, row.key, path, next))}
		/>
	{:else if row.value !== undefined}
		<div data-single>
			<ValueInput
				shape={row.shape}
				value={row.value}
				label={row.key}
				invalid={row.problems.length > 0}
				{disabled}
				onchange={(next) => onedit((form) => setValue(form, row.key, [], next))}
			/>
		</div>
	{/if}
	{#if now !== undefined}<p>The server now has <span>{now}</span>.</p>{/if}
</FieldFrame>

<style>
	[data-single] {
		display: grid;
		min-width: 0;
		justify-items: start;
	}

	[data-single] > :global(:is([data-component="input"], [data-component="select-trigger"])) {
		width: 100%;
	}

	p {
		margin: 0;
		color: var(--ink-muted);
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}

	span {
		font-family: var(--font-mono);
	}
</style>
