<script lang="ts">
	import { page } from "$app/state";
	import KeyPrompt from "#lib/legacy/components/KeyPrompt.svelte";
	import Logo from "#lib/legacy/components/Logo.svelte";
	import { getWorkspace } from "#lib/workspace.svelte.ts";

	let { children } = $props();

	const workspace = getWorkspace();

	// Live sessions take no files.
	const takesFiles = $derived(!/^\/[ie]\//.test(page.url.pathname));
	const wide = $derived(page.url.pathname.startsWith("/inspect/"));
	let dragging = $state(false);

	function onDrop(event: DragEvent) {
		event.preventDefault();
		dragging = false;
		const files = [...(event.dataTransfer?.files ?? [])];
		if (takesFiles && files.length) void workspace.read(files);
	}
</script>

<svelte:window
	ondragover={(event) => {
		event.preventDefault();
		dragging = takesFiles;
	}}
	ondragleave={(event) => {
		if (!event.relatedTarget) dragging = false;
	}}
	ondrop={onDrop}
/>

<header class="top">
	<a class="brand" href="/" aria-label="Replay diagnostics, start">
		<Logo size={26} label="" /><span>Replay diagnostics</span>
	</a>
</header>

<main class:wide>
	{@render children()}
</main>

{#if workspace.sealed}
	<KeyPrompt
		name={workspace.sealed.name}
		error={workspace.sealed.error}
		onsubmit={(key) => workspace.unseal(key)}
		oncancel={() => (workspace.sealed = undefined)}
	/>
{/if}

{#if dragging}
	<div class="drop" aria-hidden="true"><div>Drop to open</div></div>
{/if}

<style>
	.top {
		position: sticky;
		top: 0;
		z-index: 2;
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px 24px;
		padding: 10px 24px;
		background: var(--surface-raised);
		border-bottom: 1px solid var(--line);
	}
	.brand {
		display: flex;
		align-items: center;
		gap: 10px;
		color: var(--ink);
		text-decoration: none;
		font-weight: 600;
		font-family: var(--font-display);
	}
	main {
		max-width: 1280px;
		margin: 0 auto;
		padding: 24px 24px 64px;
	}
	main.wide {
		max-width: 1680px;
	}
	.drop {
		position: fixed;
		inset: 0;
		z-index: 3;
		display: grid;
		place-items: center;
		background: color-mix(in srgb, var(--surface-page) 80%, transparent);
	}
	.drop div {
		padding: 32px 48px;
		border: 2px dashed var(--accent);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		font-size: 18px;
		font-weight: 600;
	}
	@media (max-width: 640px) {
		.top {
			padding: 10px 16px;
		}
		main {
			padding: 16px 16px 48px;
		}
	}
</style>
