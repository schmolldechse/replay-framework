<script lang="ts">
	// One part of a page failed: said where its content would be, while the rest
	// of the page stays usable.
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import type { ViewErrorProps } from "./types.ts";

	let {
		title = "This view could not show the file",
		description = "Choose another view or open another file."
	}: ViewErrorProps = $props();
</script>

<div data-component="view-error" role="alert">
	<CircleAlert size={20} aria-hidden="true" />
	<div>
		<h2>{title}</h2>
		<p>{description}</p>
	</div>
</div>

<style>
	[data-component="view-error"] {
		display: flex;
		gap: 14px;
		border-left: 3px solid var(--failure);
		padding: 4px 0 4px 18px;
	}

	[data-component="view-error"] > :global(svg) {
		flex: none;
		margin-top: 2px;
		color: var(--failure-text);
	}

	h2 {
		margin: 0 0 6px;
		font-size: 1.25rem;
	}

	p {
		margin: 0;
		color: var(--ink-secondary);
	}
</style>
