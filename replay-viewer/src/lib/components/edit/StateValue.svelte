<script lang="ts">
	// A value of a revision, written out line by line. A press on it copies it as
	// JSON, and so does the key above it.
	import Check from "@lucide/svelte/icons/check";
	import Copy from "@lucide/svelte/icons/copy";
	import type { Copier } from "#lib/components/inspect/copier.svelte.ts";
	import Button from "#lib/components/ui/Button.svelte";
	import { TooltipTrigger } from "#lib/components/ui/tooltip/index.ts";
	import { lines } from "#lib/edit/lines.ts";
	import { parse, write } from "#lib/edit/value.ts";

	let { name, text, copier }: { name: string; text: string; copier: Copier } = $props();

	const id = $props.id();
	// A value that does not read as JSON is shown as it is.
	const value = $derived(parse(text));
	const json = $derived(value === undefined ? text : write(value, "  "));
	const answer = $derived(copier.answer?.id === id ? copier.answer : undefined);
</script>

<div data-state-value>
	<div data-head>
		<span data-name>{name}</span>
		<Button size="small" variant="text" onclick={() => copier.copy(`${id}-key`, json)}>
			{#if copier.answer?.id === `${id}-key` && copier.answer.copied}
				<Check aria-hidden="true" />Copied
			{:else}
				<Copy aria-hidden="true" />Copy JSON
			{/if}
		</Button>
	</div>
	<TooltipTrigger
		{id}
		tether={copier.tether}
		data-code
		data-copied={answer?.copied ? "" : undefined}
		aria-label="Copy {name} as JSON"
		onclick={() => copier.copy(id, json)}
	>
		{#if value === undefined}
			<span data-line><span data-text>{text || "empty"}</span></span>
		{:else}
			{#each lines(value) as line, index (index)}
				<span data-line>
					{#each { length: line.depth } as _, level (level)}<i data-guide></i>{/each}
					{#if line.key !== undefined}<span data-key>"{line.key}"</span><span data-colon>:</span>{/if}
					<span data-text data-bracket={line.kind === "scalar" ? undefined : ""}>{line.text}</span>
				</span>
			{/each}
		{/if}
	</TooltipTrigger>
</div>

<style>
	[data-state-value] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		border-radius: var(--radius-control);
		background: var(--surface-sunken);
		padding: 4px 10px 6px;
	}

	[data-head] {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		min-height: 28px;
	}

	[data-name] {
		color: var(--ink-muted);
		font-size: 0.75rem;
		overflow-wrap: anywhere;
	}

	/* The whole value is one press, like every other value the viewer copies. */
	:global([data-state-value] [data-code]) {
		display: block;
		max-height: 16em;
		overflow: auto;
		border: 0;
		border-radius: 4px;
		background: transparent;
		padding: 0;
		color: var(--ink);
		font: 0.8125rem/1.5 var(--font-mono);
		text-align: start;
		white-space: nowrap;
		cursor: copy;
		transition: background-color 150ms ease;
	}

	:global([data-state-value] [data-code]:is(:hover, :focus-visible)) {
		background: var(--surface-hover);
	}

	:global([data-state-value] [data-code][data-copied]) {
		background: var(--accent-subtle);
	}

	[data-line] {
		display: flex;
		align-items: baseline;
		min-height: 1.5em;
	}

	[data-guide] {
		flex: none;
		width: 16px;
		align-self: stretch;
		border-inline-start: 1px solid var(--line-strong);
	}

	[data-key] {
		color: var(--ink-secondary);
	}

	[data-colon] {
		margin-inline-end: 0.6em;
		color: var(--ink-muted);
	}

	[data-bracket] {
		color: var(--ink-muted);
	}

	@media (forced-colors: active) {
		:global([data-state-value] [data-code]:is(:hover, :focus-visible, [data-copied])) {
			outline: 1px solid Highlight;
		}
	}
</style>
