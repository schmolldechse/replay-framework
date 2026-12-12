<script lang="ts">
	// What became different, part by part.
	import type { Change } from "#lib/edit/value.ts";

	let { changes }: { changes: Change[] } = $props();
</script>

<ul data-change-list>
	{#each changes as change (change.path)}
		<li>
			<span data-path>{change.path}</span>
			<span data-values>
				{#if change.before === undefined}
					<span data-none>no value</span>
				{:else}
					<del>{change.before || "empty"}</del>
				{/if}
				<span aria-label="becomes">→</span>
				{#if change.after === undefined}
					<span data-none>removed</span>
				{:else}
					<ins>{change.after || "empty"}</ins>
				{/if}
			</span>
		</li>
	{/each}
</ul>

<style>
	ul {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 8px;
		margin: 0;
		padding: 0;
		list-style: none;
	}

	li {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 2px;
	}

	[data-path] {
		color: var(--ink-muted);
		font-family: var(--font-mono);
		font-size: 0.75rem;
		overflow-wrap: anywhere;
	}

	[data-values] {
		display: flex;
		min-width: 0;
		flex-wrap: wrap;
		align-items: baseline;
		gap: 2px 6px;
	}

	del,
	ins,
	[data-none] {
		max-width: 100%;
		max-height: 8em;
		overflow: auto;
		font-family: var(--font-mono);
		font-size: 0.8125rem;
		white-space: pre-wrap;
		overflow-wrap: anywhere;
	}

	del,
	[data-none] {
		color: var(--ink-muted);
	}

	ins {
		border-radius: var(--radius-control);
		background: var(--accent-subtle);
		padding: 0 4px;
		text-decoration: none;
	}
</style>
