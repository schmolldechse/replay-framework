<script lang="ts">
	// The frame of one field: its name, what happened to it, what can be done
	// with the whole of it, and what is wrong with it.
	import type { Snippet } from "svelte";
	import Badge from "#lib/components/ui/Badge.svelte";

	let {
		name,
		labelFor,
		type,
		changed,
		moved,
		problem,
		actions,
		children
	}: {
		name: string;
		/** Of the input the name labels, when there is one. */
		labelFor?: string;
		/** Set for a registered key: its name is an identifier. */
		type?: string;
		changed: boolean;
		/** The server's value changed since the person began to edit. */
		moved: boolean;
		problem?: string;
		actions?: Snippet;
		children: Snippet;
	} = $props();
</script>

<section data-field data-changed={changed ? "" : undefined}>
	<div data-head>
		{#if labelFor}
			<label for={labelFor}>{name}</label>
		{:else}
			<span data-name data-record={type ? "" : undefined}>{name}</span>
		{/if}
		{#if type}<span data-type>{type}</span>{/if}
		{#if changed}<Badge size="compact">changed</Badge>{/if}
		{#if moved}<Badge variant="warning" size="compact">changed on the server</Badge>{/if}
		{#if actions}<span data-actions>{@render actions()}</span>{/if}
	</div>
	{@render children()}
	{#if problem}<p role="alert">{problem}</p>{/if}
</section>

<style>
	[data-field] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 6px;
		border-bottom: 1px solid var(--line);
		border-left: 3px solid transparent;
		padding: 10px 0 12px 12px;
	}

	[data-field][data-changed] {
		border-left-color: var(--accent);
	}

	[data-head] {
		display: flex;
		min-height: 32px;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 8px;
	}

	label,
	[data-name] {
		font-weight: 600;
		overflow-wrap: anywhere;
	}

	[data-record] {
		font-family: var(--font-mono);
		font-size: 0.875rem;
	}

	[data-type] {
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	[data-actions] {
		display: flex;
		margin-inline-start: auto;
		gap: 2px;
	}

	p {
		margin: 0;
		color: var(--failure-text);
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}
</style>
