<script lang="ts">
	// A value that is copied by a press. It looks like text until it is pointed at.
	import { TooltipTrigger } from "#lib/components/ui/tooltip/index.ts";
	import type { Copier } from "./copier.svelte.ts";

	let { value, shown = value, copier }: { value: string; shown?: string; copier: Copier } = $props();

	const id = $props.id();
	const answer = $derived(copier.answer?.id === id ? copier.answer : undefined);
</script>

<TooltipTrigger
	{id}
	tether={copier.tether}
	data-copy-value
	data-copied={answer?.copied ? "" : undefined}
	onclick={() => copier.copy(id, value)}
>
	{shown}
</TooltipTrigger>

<style>
	:global([data-copy-value]) {
		/* The negative margins must not cost the value room. */
		max-width: calc(100% + 8px);
		margin: 0 -4px;
		border: 0;
		border-radius: 4px;
		background: transparent;
		padding: 0 4px;
		color: inherit;
		font: inherit;
		text-align: start;
		white-space: pre-wrap;
		overflow-wrap: anywhere;
		cursor: copy;
		transition: background-color 150ms ease;
	}

	:global([data-copy-value]:is(:hover, :focus-visible)) {
		background: var(--accent-subtle);
	}

	:global([data-copy-value][data-copied]) {
		background: var(--accent-subtle);
		color: var(--accent-hover);
	}

	@media (forced-colors: active) {
		:global([data-copy-value]:is(:hover, :focus-visible, [data-copied])) {
			outline: 1px solid Highlight;
		}
	}
</style>
