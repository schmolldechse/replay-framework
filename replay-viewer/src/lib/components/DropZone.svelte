<script lang="ts">
	// Accepts report.json and session dumps by drop or by file picker. The
	// files never leave the browser.
	import Logo from "./Logo.svelte";

	let {
		onfiles,
		onexample,
		error
	}: {
		onfiles: (files: File[]) => void;
		onexample: () => void;
		error?: string;
	} = $props();

	let input: HTMLInputElement;
</script>

<div class="empty">
	<Logo size={72} />
	<h1>Replay diagnostics</h1>
	<p>
		Open a report link from the chat, or a <code>.replayreport</code> file, a <code>report.json</code> or a session dump. Drop files
		anywhere on this page. They stay in your browser; nothing is uploaded.
	</p>
	<div class="actions">
		<button class="button primary" type="button" onclick={() => input.click()}>Choose files</button>
		<button class="button" type="button" onclick={onexample}>Open example</button>
	</div>
	{#if error}
		<p class="error" role="alert">{error}</p>
	{/if}
	<input
		bind:this={input}
		type="file"
		accept=".json,.replayreport,application/json"
		multiple
		hidden
		onchange={() => {
			if (input.files?.length) onfiles([...input.files]);
			input.value = "";
		}}
	/>
</div>

<style>
	.empty {
		max-width: 560px;
		margin: 12vh auto 0;
		padding: 0 16px;
		text-align: center;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 12px;
	}
	h1 {
		font-size: 28px;
		margin: 8px 0 0;
	}
	p {
		margin: 0;
	}
	.actions {
		display: flex;
		gap: 12px;
		margin-top: 8px;
	}
	.error {
		color: var(--failure-text);
		font-weight: 500;
	}
</style>
