<script lang="ts">
	import type { Snippet } from "svelte";

	let {
		title,
		children,
		actions,
		flush = false
	}: {
		title?: string;
		children: Snippet;
		actions?: Snippet;
		flush?: boolean;
	} = $props();
</script>

<section class="card" class:flush>
	{#if title || actions}
		<header>
			{#if title}<h3>{title}</h3>{/if}
			{#if actions}<div class="actions">{@render actions()}</div>{/if}
		</header>
	{/if}
	{@render children()}
</section>

<style>
	.card {
		background: var(--surface-raised);
		border: 1px solid var(--line);
		border-radius: var(--radius-panel);
		box-shadow: var(--panel-shadow);
		padding: 20px;
		min-width: 0;
	}
	.card.flush {
		padding: 0;
		overflow: hidden;
	}
	.card.flush header {
		padding: 16px 20px 0;
	}
	header {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 12px;
		margin-bottom: 12px;
	}
	header h3 {
		margin: 0;
	}
	.actions {
		margin-left: auto;
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		align-items: center;
	}
</style>
