<script lang="ts">
	// Title, description and the values of the registered keys, with the bar
	// that stays at the lower edge to save or discard.
	import Plus from "@lucide/svelte/icons/plus";
	import type { SvelteSet } from "svelte/reactivity";
	import Button from "#lib/components/ui/Button.svelte";
	import { InputControl, InputRoot, InputTextarea } from "#lib/components/ui/input/index.ts";
	import { SelectContent, SelectItem, SelectRoot, SelectTrigger, SelectViewport } from "#lib/components/ui/select/index.ts";
	import {
		addValue,
		description,
		DESCRIPTION,
		descriptionChanged,
		draft,
		type Form,
		newForm,
		reset,
		rows,
		setDescription,
		setTitle,
		title,
		TITLE,
		titleChanged,
		titleProblem
	} from "#lib/edit/form.ts";
	import { typeName } from "#lib/edit/shape.ts";
	import FieldFrame from "./FieldFrame.svelte";
	import KeyField from "./KeyField.svelte";

	let {
		form,
		disabled,
		saving,
		open,
		onedit,
		onsave
	}: {
		form: Form;
		disabled: boolean;
		saving: boolean;
		/** The unfolded parts of the trees, kept while the form is not shown. */
		open: SvelteSet<string>;
		onedit: (change: (form: Form) => Form) => void;
		onsave: () => void;
	} = $props();

	const id = $props.id();

	const entries = $derived(rows(form));
	const present = $derived(
		entries.filter((row) => row.stored !== undefined || row.value !== undefined || row.json !== undefined)
	);
	const unset = $derived(entries.filter((row) => !present.includes(row)));
	const count = $derived(
		Number(titleChanged(form)) + Number(descriptionChanged(form)) + entries.filter((row) => row.changed).length
	);
	const wrong = $derived(titleProblem(form) !== undefined || entries.some((row) => row.problems.length));
	const ready = $derived(draft(form) !== undefined);
</script>

{#snippet back(field: string, name: string)}
	<Button
		size="small"
		variant="text"
		aria-label="Reset {name}"
		{disabled}
		onclick={() => onedit((current) => reset(current, field))}
	>
		Reset
	</Button>
{/snippet}

{#snippet titleActions()}
	{#if titleChanged(form) || form.moved.includes(TITLE)}{@render back(TITLE, "Title")}{/if}
{/snippet}

{#snippet descriptionActions()}
	{#if descriptionChanged(form) || form.moved.includes(DESCRIPTION)}{@render back(DESCRIPTION, "Description")}{/if}
{/snippet}

<div data-metadata-form>
	<FieldFrame
		name="Title"
		labelFor="{id}-title"
		changed={titleChanged(form)}
		moved={form.moved.includes(TITLE)}
		problem={titleProblem(form)}
		actions={titleActions}
	>
		<InputRoot invalid={titleProblem(form) !== undefined} readonly={disabled}>
			<InputControl
				id="{id}-title"
				autocomplete="off"
				value={title(form)}
				onValueChange={(next) => onedit((current) => setTitle(current, String(next ?? "")))}
			/>
		</InputRoot>
	</FieldFrame>

	<FieldFrame
		name="Description"
		labelFor="{id}-description"
		changed={descriptionChanged(form)}
		moved={form.moved.includes(DESCRIPTION)}
		actions={descriptionActions}
	>
		<InputRoot readonly={disabled}>
			<InputTextarea
				id="{id}-description"
				rows={Math.min(12, Math.max(3, description(form).split("\n").length))}
				value={description(form)}
				onValueChange={(next) => onedit((current) => setDescription(current, next))}
			/>
		</InputRoot>
	</FieldFrame>

	{#each present as row (row.key)}
		<KeyField {row} moved={form.moved.includes(row.key)} {open} {disabled} {onedit} />
	{/each}

	{#if unset.length}
		<div data-unset>
			<SelectRoot
				type="single"
				value=""
				onValueChange={(next) => onedit((current) => addValue(current, String(next)))}
				items={unset.map((row) => ({ value: row.key, label: row.key }))}
				{disabled}
			>
				<SelectTrigger aria-label="Add a value">
					{#snippet child({ props })}
						<Button {...props}><Plus aria-hidden="true" />Add a value</Button>
					{/snippet}
				</SelectTrigger>
				<SelectContent align="start" matchTriggerWidth={false}>
					<SelectViewport>
						{#each unset as row (row.key)}
							<SelectItem value={row.key} label={row.key}>
								<span data-option>
									<span data-record>{row.key}</span>
									<span data-detail>{typeName(row.shape)}</span>
								</span>
							</SelectItem>
						{/each}
					</SelectViewport>
				</SelectContent>
			</SelectRoot>
			<span data-detail>Keys are registered by plugins on the server.</span>
		</div>
	{/if}

	<div data-bar>
		<span data-state role="status" data-wrong={wrong ? "" : undefined}>
			{#if wrong}
				Correct the marked fields first.
			{:else if count}
				{count} changed {count === 1 ? "field" : "fields"}
			{:else}
				Nothing changed.
			{/if}
		</span>
		<Button disabled={disabled || !count} onclick={() => onedit((current) => newForm(current.base))}>Discard changes</Button>
		<Button variant="primary" disabled={disabled || !ready} loading={saving} loadingLabel="Saving" onclick={onsave}>
			Save
		</Button>
	</div>
</div>

<style>
	[data-metadata-form] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		align-content: start;
	}

	[data-unset] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px 12px;
		padding: 12px 0;
	}

	[data-option] {
		display: grid;
		min-width: 0;
	}

	[data-record] {
		font-family: var(--font-mono);
		font-size: 0.8125rem;
	}

	[data-detail] {
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	[data-bar] {
		position: sticky;
		z-index: 2;
		bottom: 8px;
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 10px;
		margin-top: 8px;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		padding: 10px 12px;
	}

	[data-state] {
		margin-inline-end: auto;
		color: var(--ink-secondary);
	}

	[data-state][data-wrong] {
		color: var(--failure-text);
	}

	/* The two keys stay on one line below what they are about. */
	@media (max-width: 30rem) {
		[data-state] {
			flex-basis: 100%;
		}
	}
</style>
