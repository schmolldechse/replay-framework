<script lang="ts">
	// The frame of the live sessions, which are not rebuilt yet.
	import { page } from "$app/state";
	import Logo from "#lib/legacy/components/Logo.svelte";

	let { children } = $props();

	const wide = $derived(page.url.pathname.startsWith("/inspect/"));
</script>

<header class="top">
	<a class="brand" href="/" aria-label="Replay diagnostics, start">
		<Logo size={26} label="" /><span>Replay diagnostics</span>
	</a>
</header>

<main class:wide>
	{@render children()}
</main>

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
	@media (max-width: 640px) {
		.top {
			padding: 10px 16px;
		}
		main {
			padding: 16px 16px 48px;
		}
	}
</style>
