<script lang="ts">
	// Asks for the key of an encrypted report. The server shows it in chat.
	import KeyRound from "@lucide/svelte/icons/key-round";
	import Button from "../ui/Button.svelte";
	import Label from "../ui/Label.svelte";
	import { InputControl, InputDescription, InputError, InputRoot } from "../ui/input/index.ts";
	import type { KeyFormProps } from "./types.ts";

	let { sealed, onkey, oncancel }: KeyFormProps = $props();

	const id = $props.id();
	let key = $state("");
</script>

<svelte:window
	onkeydown={(event) => {
		if (event.key === "Escape") oncancel();
	}}
/>

<form
	data-component="key-form"
	onsubmit={(event) => {
		event.preventDefault();
		if (key.trim()) onkey(key);
	}}
>
	<p data-key-file>{sealed.name}</p>
	<InputRoot invalid={Boolean(sealed.error)} hasDescription>
		<Label for={id}>Report key</Label>
		<InputControl
			{id}
			bind:value={() => key, (next) => (key = String(next ?? ""))}
			data-value-kind="record"
			placeholder="Paste the key"
			autocomplete="off"
			spellcheck="false"
			{@attach (node: HTMLElement) => node.focus()}
		/>
		<InputDescription>The server showed it in chat when it wrote the file.</InputDescription>
		<InputError>{sealed.error}</InputError>
	</InputRoot>
	<div data-key-actions>
		<Button type="submit" disabled={!key.trim()}><KeyRound aria-hidden="true" />Open report</Button>
		<Button variant="text" onclick={oncancel}>Cancel</Button>
	</div>
</form>

<style>
	form {
		display: grid;
		width: min(100%, 26rem);
		margin-top: 12px;
		gap: 20px;
		text-align: left;
	}

	[data-key-file] {
		margin: 0;
		color: var(--ink-secondary);
		font: 0.8125rem var(--font-mono);
		text-align: center;
		overflow-wrap: anywhere;
	}

	[data-key-actions] {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 12px 18px;
	}
</style>
