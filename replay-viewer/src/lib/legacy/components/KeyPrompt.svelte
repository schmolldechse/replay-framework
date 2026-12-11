<script lang="ts">
	// Asks for the key of a dropped report file. The server shows it in chat.
	let {
		name,
		error,
		onsubmit,
		oncancel
	}: {
		name: string;
		error?: string;
		onsubmit: (key: string) => void;
		oncancel: () => void;
	} = $props();

	let key = $state("");
	let input: HTMLInputElement;
	$effect(() => input.focus());
</script>

<svelte:window
	onkeydown={(event) => {
		if (event.key === "Escape") oncancel();
	}}
/>

<div class="backdrop">
	<div class="dialog" role="dialog" aria-modal="true" aria-labelledby="key-title">
		<form
			onsubmit={(event) => {
				event.preventDefault();
				onsubmit(key);
			}}
		>
			<h2 id="key-title">Key of {name}</h2>
			<p>The report is encrypted. The server showed its key in chat when it wrote the file.</p>
			<label for="report-key">Report key</label>
			<input id="report-key" bind:this={input} bind:value={key} autocomplete="off" spellcheck="false" />
			{#if error}<p class="error" role="alert">{error}</p>{/if}
			<div class="actions">
				<button class="button" type="button" onclick={oncancel}>Cancel</button>
				<button class="button primary" type="submit" disabled={!key.trim()}>Open</button>
			</div>
		</form>
	</div>
</div>

<style>
	.backdrop {
		position: fixed;
		inset: 0;
		z-index: 4;
		display: grid;
		place-items: center;
		padding: 16px;
		background: color-mix(in srgb, var(--surface-page) 82%, transparent);
	}
	.dialog {
		width: min(480px, 100%);
	}
	form {
		display: flex;
		flex-direction: column;
		gap: 10px;
		padding: 24px;
		background: var(--surface-raised);
		border: 1px solid var(--line);
		border-radius: var(--radius-panel);
		box-shadow: var(--overlay-shadow);
	}
	h2 {
		overflow-wrap: anywhere;
	}
	p {
		margin: 0;
	}
	label {
		font-size: 13px;
		font-weight: 500;
	}
	input {
		font-family: var(--font-mono);
		font-size: 13px;
		padding: 8px 10px;
		min-height: 38px;
		color: var(--ink);
		background: var(--surface-page);
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-control);
	}
	.error {
		color: var(--failure-text);
		font-weight: 500;
	}
	.actions {
		display: flex;
		justify-content: flex-end;
		gap: 8px;
		margin-top: 6px;
	}
	button:disabled {
		opacity: 0.5;
		cursor: default;
	}
</style>
