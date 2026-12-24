<script lang="ts">
	// The page for everything that could not be loaded: the status very large, a rule, a general
	// sentence and the way back. It takes everything as props, so that it works without the page that
	// failed.
	import ArrowRight from "@lucide/svelte/icons/arrow-right";
	import RotateCcw from "@lucide/svelte/icons/rotate-ccw";
	import Identity from "../brand/Identity.svelte";
	import Mark from "../brand/Mark.svelte";
	import Button from "../ui/Button.svelte";
	import TooltipProvider from "../ui/tooltip/TooltipProvider.svelte";
	import ShellFile from "./ShellFile.svelte";
	import type { PageErrorProps } from "./types.ts";

	let { status, subject = "page", description, area, incident, retry }: PageErrorProps = $props();

	const retryable = $derived(retry ?? (status ?? 0) >= 500);
</script>

<div data-component="page-error">
	<header>
		<Identity {area} />
	</header>

	<main>
		{#if status}
			<p data-error-status><span>HTTP status </span>{status}</p>
		{:else}
			<p data-error-status data-error-mark><Mark /></p>
		{/if}

		<section>
			<h1>An error occurred</h1>
			<p data-error-description>{description ?? `This ${subject} could not be loaded. Please try again later.`}</p>
			<div data-error-actions>
				{#if retryable}
					<!-- A reload, not a link to the same address: that would not leave a
					     page whose address ends in a fragment, such as a report's key. -->
					<Button onclick={() => location.reload()}><RotateCcw aria-hidden="true" />Try again</Button>
					<Button variant="text" href="/">Back to start<ArrowRight aria-hidden="true" /></Button>
				{:else}
					<Button href="/">Back to start<ArrowRight aria-hidden="true" /></Button>
				{/if}
			</div>
			{#if incident}
				<div data-error-incident>
					<TooltipProvider>
						<ShellFile kind="incident" value={incident} short={incident.slice(0, 8)} />
					</TooltipProvider>
				</div>
			{/if}
		</section>
	</main>
</div>

<style>
	[data-component="page-error"] {
		display: flex;
		min-height: 100svh;
		flex-direction: column;
	}

	header {
		padding: 20px 20px 0;
	}

	main {
		display: grid;
		width: min(100%, 72rem);
		flex: 1;
		grid-template-columns: minmax(0, 1fr);
		align-content: center;
		gap: 28px;
		margin-inline: auto;
		padding: 32px 20px 48px;
	}

	[data-error-status] {
		margin: 0;
		color: var(--ink);
		font-family: var(--font-display);
		font-size: clamp(7rem, 30vw, 12rem);
		font-variant-numeric: tabular-nums;
		letter-spacing: -0.02em;
		line-height: 1;
	}

	/* Read out before the number, not shown. */
	[data-error-status] > span {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	[data-error-mark] :global([data-mark]) {
		display: block;
		width: 4.4rem;
		height: 5.6rem;
	}

	section {
		min-width: 0;
		border-top: 1px solid var(--line);
		padding-top: 24px;
	}

	h1 {
		margin: 0;
		font-size: clamp(1.75rem, 3.5vw, 2.25rem);
		font-weight: 500;
		line-height: 1.12;
		text-wrap: balance;
	}

	[data-error-description] {
		max-width: 36ch;
		margin: 14px 0 0;
		color: var(--ink-muted);
		font-size: 1.0625rem;
		line-height: 1.6;
	}

	[data-error-actions] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 12px 18px;
		margin-top: 28px;
	}

	[data-error-incident] {
		margin-top: 20px;
		margin-left: -4px;
	}

	@media (min-width: 48rem) {
		header {
			padding: 24px 40px 0;
		}

		main {
			grid-template-columns: minmax(0, 0.95fr) minmax(0, 1fr);
			align-items: center;
			gap: clamp(2rem, 6vw, 6rem);
			padding: 48px 40px 64px;
		}

		[data-error-status] {
			justify-self: end;
			font-size: clamp(9rem, 18vw, 15rem);
		}

		[data-error-mark] :global([data-mark]) {
			width: 9rem;
			height: 11.5rem;
		}

		section {
			border-top: 0;
			border-left: 1px solid var(--line);
			padding: 24px 0 24px clamp(1.5rem, 3vw, 3rem);
		}
	}
</style>
