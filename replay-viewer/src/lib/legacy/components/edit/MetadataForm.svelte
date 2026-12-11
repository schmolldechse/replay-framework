<script lang="ts">
	import { lines } from "#lib/edit/display.ts";
	import {
		DESCRIPTION,
		description,
		descriptionChanged,
		draft,
		type Form,
		reset,
		rows,
		setDescription,
		setTitle,
		TITLE,
		title,
		titleChanged,
		titleProblem
	} from "#lib/edit/form.ts";
	import FieldShell from "./FieldShell.svelte";
	import ValueField from "./ValueField.svelte";

	let {
		form,
		disabled,
		saving,
		onedit,
		onsave
	}: {
		form: Form;
		disabled: boolean;
		saving: boolean;
		onedit: (change: (form: Form) => Form) => void;
		onsave: () => void;
	} = $props();

	const entries = $derived(rows(form));
	const ready = $derived(draft(form) !== undefined);
	const problem = $derived(titleProblem(form));
	const blocked = $derived(problem !== undefined || entries.some((entry) => entry.problem));
</script>

<form
	onsubmit={(event) => {
		event.preventDefault();
		onsave();
	}}
>
	<FieldShell
		id="field-title"
		label="Title"
		changed={titleChanged(form)}
		moved={form.moved.includes(TITLE)}
		{problem}
		{disabled}
		onreset={() => onedit((current) => reset(current, TITLE))}
	>
		<input
			id="field-title"
			type="text"
			autocomplete="off"
			readonly={disabled}
			value={title(form)}
			aria-invalid={problem !== undefined}
			aria-describedby={problem ? "field-title-problem" : undefined}
			oninput={(event) => {
				const value = event.currentTarget.value;
				onedit((current) => setTitle(current, value));
			}}
		/>
	</FieldShell>

	<FieldShell
		id="field-description"
		label="Description"
		changed={descriptionChanged(form)}
		moved={form.moved.includes(DESCRIPTION)}
		{disabled}
		onreset={() => onedit((current) => reset(current, DESCRIPTION))}
	>
		<textarea
			id="field-description"
			rows={lines(description(form), 4)}
			readonly={disabled}
			value={description(form)}
			oninput={(event) => {
				const value = event.currentTarget.value;
				onedit((current) => setDescription(current, value));
			}}></textarea>
	</FieldShell>

	{#each entries as row (row.key)}
		<ValueField {row} moved={form.moved.includes(row.key)} {disabled} {onedit} />
	{/each}

	<div class="submit">
		<button class="button primary" type="submit" disabled={disabled || saving || !ready}>
			{saving ? "Saving ..." : "Save"}
		</button>
		<span class="muted">
			{#if blocked}Correct the marked fields first.{:else if !ready}Nothing changed.{:else}The server asks you to confirm.{/if}
		</span>
	</div>
</form>

<style>
	form {
		display: flex;
		flex-direction: column;
		gap: 20px;
	}
	.submit {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 12px;
		padding-left: 15px;
	}
	.button:disabled {
		opacity: 0.5;
		cursor: default;
	}
</style>
