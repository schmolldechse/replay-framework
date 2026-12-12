<script lang="ts">
	// The revisions of the metadata, newest first, each with what it changed.
	import { SvelteSet } from "svelte/reactivity";
	import { Copier } from "#lib/components/inspect/copier.svelte.ts";
	import Badge from "#lib/components/ui/Badge.svelte";
	import Button from "#lib/components/ui/Button.svelte";
	import { TooltipArrow, TooltipContent, TooltipRoot } from "#lib/components/ui/tooltip/index.ts";
	import type { History } from "#lib/edit/controller.ts";
	import { fieldName, revisionChanges } from "#lib/edit/display.ts";
	import { dateTime } from "#lib/format.ts";
	import type { HistoryRevision } from "#lib/generated/editor.ts";
	import ChangeList from "./ChangeList.svelte";
	import StateValue from "./StateValue.svelte";

	let {
		history,
		current,
		disabled,
		ontake,
		onmore
	}: {
		history: History;
		/** The revision the form is based on. */
		current: number;
		disabled: boolean;
		ontake: (revision: HistoryRevision) => void;
		onmore: () => void;
	} = $props();

	const id = $props.id();

	/** The revisions shown as a whole. */
	const whole = new SvelteSet<number>();
	const toggle = (revision: number) => (whole.has(revision) ? whole.delete(revision) : whole.add(revision));

	// One tooltip for every value of the list, which also says that a value was copied.
	const copier = new Copier();
	let triggerId = $state<string>();
	const answer = $derived(copier.answer?.id === triggerId ? copier.answer : undefined);

	const texts = (revision: HistoryRevision): [string, string][] => [
		[fieldName("title"), revision.title],
		[fieldName("description"), revision.description]
	];
</script>

<section data-history aria-labelledby="{id}-title">
	<h2 id="{id}-title">History</h2>
	<ol>
		{#each history.revisions as revision, index (revision.revision)}
			{@const older = history.revisions[index + 1]}
			<li>
				<div data-head>
					<h3>Revision {revision.revision}</h3>
					{#if revision.revision === current}<Badge size="compact">current</Badge>{/if}
					<span data-muted>{dateTime(revision.timestamp)} · {revision.operation.toLowerCase()}</span>
				</div>
				{#if older}
					{@const changed = revisionChanges(older, revision)}
					{#if changed.length}
						<ChangeList changes={changed} />
					{:else}
						<p data-muted>No field differs from the revision before.</p>
					{/if}
				{:else}
					<p data-muted>
						{history.next === undefined ? "The first revision." : "Load older revisions to see what changed."}
					</p>
				{/if}
				{#if revision.unreadable.length}
					<p data-muted>
						Cannot be read: <span data-record>{revision.unreadable.join(", ")}</span>. Taking this revision leaves it as it is.
					</p>
				{/if}
				{#if whole.has(revision.revision)}
					<div data-state>
						<dl>
							{#each texts(revision) as [name, value] (name)}
								<dt>{name}</dt>
								<dd>{value || "empty"}</dd>
							{/each}
						</dl>
						{#each Object.entries(revision.values) as [name, value] (name)}
							<StateValue {name} text={value} {copier} />
						{/each}
					</div>
				{/if}
				<div data-actions>
					<Button
						size="small"
						aria-label="Take revision {revision.revision} into the form"
						{disabled}
						onclick={() => ontake(revision)}
					>
						Take into form
					</Button>
					<Button
						size="small"
						variant="text"
						aria-expanded={whole.has(revision.revision)}
						onclick={() => toggle(revision.revision)}
					>
						{whole.has(revision.revision) ? "Hide whole state" : "Show whole state"}
					</Button>
				</div>
			</li>
		{/each}
	</ol>
	{#if history.error}<p data-foot data-problem role="alert">The history could not be read: {history.error}</p>{/if}
	{#if history.loading}
		<p data-foot data-muted role="status">Reading the history</p>
	{:else if history.next !== undefined}
		<div data-foot><Button size="small" {disabled} onclick={onmore}>Load more</Button></div>
	{/if}
	<TooltipRoot tether={copier.tether} bind:triggerId delayDuration={300} disableCloseOnTriggerClick>
		<TooltipContent>
			{answer ? (answer.copied ? "Copied" : "Copying failed") : "Click to copy"}
			<TooltipArrow />
		</TooltipContent>
	</TooltipRoot>
	<!-- Said aloud too, and there where no tooltip is: on touch screens. -->
	<span class="sr-only" role="status">
		{copier.answer ? (copier.answer.copied ? "Copied" : "Copying failed") : ""}
	</span>
</section>

<style>
	section {
		min-width: 0;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
	}

	h2 {
		margin: 0;
		border-bottom: 1px solid var(--line-strong);
		padding: 10px 14px;
		font-size: 0.875rem;
	}

	ol {
		margin: 0;
		padding: 0;
		list-style: none;
	}

	li {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 8px;
		border-bottom: 1px solid var(--line);
		padding: 12px 14px;
	}

	li:last-child {
		border-bottom: 0;
	}

	[data-head],
	[data-actions] {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 8px;
	}

	h3 {
		margin: 0;
		font-size: 0.875rem;
	}

	p {
		margin: 0;
	}

	[data-muted] {
		color: var(--ink-muted);
		font-size: 0.8125rem;
	}

	[data-record],
	dd {
		font-family: var(--font-mono);
		overflow-wrap: anywhere;
	}

	[data-state] {
		display: grid;
		min-width: 0;
		gap: 8px;
	}

	dl {
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		margin: 0;
		border-radius: var(--radius-control);
		background: var(--surface-sunken);
		padding: 8px 10px;
	}

	dt {
		color: var(--ink-muted);
		font-size: 0.75rem;
		overflow-wrap: anywhere;
	}

	dd {
		max-height: 10em;
		overflow: auto;
		margin: 0 0 6px;
		font-size: 0.8125rem;
		white-space: pre-wrap;
	}

	[data-foot] {
		border-top: 1px solid var(--line);
		padding: 10px 14px;
	}

	[data-problem] {
		color: var(--failure-text);
	}
</style>
