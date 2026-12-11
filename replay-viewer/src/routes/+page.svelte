<script lang="ts">
	// The start page: the logo in the middle, below it what to do. Files are
	// chosen here or dropped anywhere on the page.
	import ArrowRight from "@lucide/svelte/icons/arrow-right";
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import FolderOpen from "@lucide/svelte/icons/folder-open";
	import Upload from "@lucide/svelte/icons/upload";
	import Mark from "#lib/components/brand/Mark.svelte";
	import KeyForm from "#lib/components/start/KeyForm.svelte";
	import Button from "#lib/components/ui/Button.svelte";
	import { getWorkspace } from "#lib/workspace.svelte.ts";

	const workspace = getWorkspace();

	let dragging = $state(false);
	let input: HTMLInputElement;

	// Only files are taken: dragged text or a link is left to the browser.
	const holdsFiles = (event: DragEvent) => event.dataTransfer?.types.includes("Files") ?? false;

	function over(event: DragEvent) {
		if (!holdsFiles(event)) return;
		event.preventDefault();
		dragging = true;
	}

	function drop(event: DragEvent) {
		if (!holdsFiles(event)) return;
		event.preventDefault();
		dragging = false;
		const files = [...(event.dataTransfer?.files ?? [])];
		if (files.length) void workspace.read(files);
	}
</script>

<svelte:head><title>Replay</title></svelte:head>

<svelte:window
	ondragenter={over}
	ondragover={over}
	ondragleave={(event) => {
		// No related target: the pointer has left the window.
		if (!event.relatedTarget) dragging = false;
	}}
	ondrop={drop}
/>

<main data-component="start-page">
	<div data-start-mark><Mark /></div>
	<p data-start-name>Replay</p>

	{#if workspace.sealed}
		<h1>This report needs its key</h1>
		{#key workspace.sealed.name}
			<KeyForm
				sealed={workspace.sealed}
				onkey={(key) => workspace.unseal(key)}
				oncancel={() => (workspace.sealed = undefined)}
			/>
		{/key}
	{:else}
		<h1>Open a replay report</h1>
		<p data-start-lead>
			<span data-start-pointer>Drop a file anywhere on this page or choose one.</span>
			<span data-start-touch>Choose a file from this device.</span>
			It stays in your browser.
		</p>

		{#if workspace.failure}
			<div data-start-failure role="alert">
				<CircleAlert size={18} aria-hidden="true" />
				<p>
					<strong>{workspace.failure.file} could not be opened.</strong>
					{workspace.failure.reason}
				</p>
			</div>
		{/if}

		<div data-start-actions>
			<Button onclick={() => input.click()}><FolderOpen aria-hidden="true" />Choose files</Button>
			<Button variant="text" onclick={() => workspace.example()}>Open example<ArrowRight aria-hidden="true" /></Button>
		</div>

		<ul aria-label="Files it opens">
			<li>Report file (.replayreport)</li>
			<li>report.json</li>
			<li>Session dump</li>
		</ul>
	{/if}

	<input
		bind:this={input}
		type="file"
		accept=".json,.replayreport,application/json"
		multiple
		hidden
		onchange={() => {
			if (input.files?.length) void workspace.read([...input.files]);
			// So that choosing the same file again is reported again.
			input.value = "";
		}}
	/>
</main>

{#if dragging}
	<div data-start-drop aria-hidden="true">
		<p><Upload size={22} />Drop to open</p>
	</div>
{/if}

<style>
	main {
		display: flex;
		box-sizing: border-box;
		min-height: 100svh;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		padding: 32px 20px 48px;
		text-align: center;
	}

	[data-start-mark] :global([data-mark]) {
		display: block;
		width: 3.75rem;
		height: 4.8rem;
	}

	[data-start-name] {
		margin: 14px 0 32px;
		color: var(--ink);
		font: 600 2.25rem/1 var(--font-display);
	}

	h1 {
		margin: 0;
		font-size: 1.375rem;
		font-weight: 500;
		text-wrap: balance;
	}

	[data-start-lead] {
		max-width: 36ch;
		margin: 14px 0 0;
		color: var(--ink-muted);
		font-size: 1.0625rem;
		line-height: 1.6;
	}

	[data-start-touch] {
		display: none;
	}

	[data-start-failure] {
		display: flex;
		max-width: 40ch;
		margin-top: 22px;
		gap: 10px;
		border-left: 3px solid var(--failure);
		padding: 2px 0 2px 14px;
		text-align: left;
		overflow-wrap: anywhere;
	}

	[data-start-failure] > :global(svg) {
		flex: none;
		margin-top: 3px;
		color: var(--failure-text);
	}

	[data-start-failure] p {
		min-width: 0;
		margin: 0;
		color: var(--ink-secondary);
		line-height: 1.5;
	}

	[data-start-failure] strong {
		display: block;
		color: var(--ink);
	}

	[data-start-actions] {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 12px 18px;
		margin-top: 26px;
	}

	ul {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 4px 18px;
		margin: 28px 0 0;
		padding: 0;
		color: var(--ink-muted);
		font: 0.75rem var(--font-mono);
		list-style: none;
	}

	[data-start-drop] {
		position: fixed;
		inset: 12px;
		display: grid;
		place-items: center;
		border: 2px dashed var(--accent);
		border-radius: var(--radius-panel);
		background: color-mix(in srgb, var(--surface-page) 88%, transparent);
		/* The drop goes to the window, not to this. */
		pointer-events: none;
	}

	[data-start-drop] p {
		display: flex;
		align-items: center;
		gap: 10px;
		margin: 0;
		font: 600 1.25rem var(--font-display);
	}

	/* A finger drags no files. */
	@media (pointer: coarse) {
		[data-start-pointer] {
			display: none;
		}

		[data-start-touch] {
			display: inline;
		}
	}
</style>
