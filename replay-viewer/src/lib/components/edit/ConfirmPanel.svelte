<script lang="ts">
	// A change that waits for its confirmation on the server: the command that
	// confirms it and what it would write.
	import Copy from "@lucide/svelte/icons/copy";
	import Button from "#lib/components/ui/Button.svelte";
	import { proposalChanges } from "#lib/edit/display.ts";
	import type { Proposal } from "#lib/generated/editor.ts";
	import ChangeList from "./ChangeList.svelte";

	let { pending, ended }: { pending: Proposal; ended: boolean } = $props();

	const id = $props.id();
	const command = $derived(`/replay edit apply ${pending.code}`);
	/** The command last copied; a newer code is not copied yet. */
	let copied = $state<string>();

	async function copy() {
		const text = command;
		try {
			await navigator.clipboard.writeText(text);
			copied = text;
		} catch {
			// Without the clipboard the command can still be selected.
		}
	}
</script>

<section data-confirm aria-labelledby="{id}-title">
	<h2 id="{id}-title">Waiting for your confirmation</h2>
	<p role="status">
		{ended
			? "This change waited for its confirmation when the connection was lost. Reconnect to learn what became of it."
			: "Run this in game or on the console. It shows the change once more before writing it."}
	</p>
	<div data-command>
		<code>{command}</code>
		<Button onclick={copy}><Copy aria-hidden="true" />{copied === command ? "Copied" : "Copy"}</Button>
	</div>
	<ChangeList changes={proposalChanges(pending)} />
</section>

<style>
	section {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 10px;
		border: 1px solid var(--accent);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		padding: 14px;
	}

	h2 {
		margin: 0;
		font-size: 1rem;
	}

	p {
		margin: 0;
		color: var(--ink-secondary);
	}

	[data-command] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px;
	}

	code {
		min-width: 0;
		flex: 1;
		border-radius: var(--radius-control);
		background: var(--surface-sunken);
		padding: 9px 12px;
		font-family: var(--font-mono);
		font-weight: 600;
		overflow-wrap: anywhere;
		user-select: all;
	}
</style>
