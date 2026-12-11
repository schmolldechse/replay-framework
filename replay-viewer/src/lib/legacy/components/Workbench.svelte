<script lang="ts">
	// The views of a report and a session dump, with their navigation. A view
	// that fails on a document leaves the rest of the page usable.
	import Overview from "../views/Overview.svelte";
	import Packets from "../views/Packets.svelte";
	import Segments from "../views/Segments.svelte";
	import Session from "../views/Session.svelte";
	import Timeline from "../views/Timeline.svelte";
	import { type Documents, type ViewId, viewsOf } from "#lib/views/navigation.ts";

	let {
		documents,
		view,
		base = "",
		suffix = "",
		onclose
	}: {
		documents: Documents;
		/** The view the address names; the first of the documents when it has none. */
		view?: ViewId;
		/** The address the views live under. */
		base?: string;
		/** Kept on every link, such as the fragment with a report's key. */
		suffix?: string;
		onclose?: (kind: "report" | "session") => void;
	} = $props();

	const views = $derived(viewsOf(documents));
	const current = $derived(views.some((entry) => entry.id === view) ? view : views[0]?.id);
	const { report, session } = $derived(documents);
</script>

<div class="bar">
	<nav aria-label="Views">
		{#each views as entry (entry.id)}
			<a href={`${base}/${entry.id}${suffix}`} aria-current={current === entry.id ? "page" : undefined}>{entry.label}</a>
		{/each}
	</nav>
	<div class="files">
		{#if report}
			<span class="file" title={report.name}>
				<span class="mono">{report.report.replay.replayId.slice(0, 8)}</span>
				{#if onclose}<button type="button" aria-label="Close report" onclick={() => onclose("report")}>×</button>{/if}
			</span>
		{/if}
		{#if session}
			<span class="file" title={session.name}>
				session <span class="mono">{session.session.session.slice(0, 8)}</span>
				{#if onclose}<button type="button" aria-label="Close session dump" onclick={() => onclose("session")}>×</button>{/if}
			</span>
		{/if}
	</div>
</div>

{#key `${current} ${report?.name} ${session?.name}`}
	<svelte:boundary>
		{#if current === "overview" && report}
			<Overview report={report.report} />
		{:else if current === "timeline" && report}
			<Timeline report={report.report} />
		{:else if current === "segments" && report}
			<Segments report={report.report} />
		{:else if current === "packets" && report}
			<Packets report={report.report} />
		{:else if current === "playback" && session}
			<Session
				session={session.session}
				replayMatches={report ? report.report.replay.replayId === session.session.replay : undefined}
			/>
		{/if}
		{#snippet failed()}
			<p class="error" role="alert">This view could not show the file. Try another view or file.</p>
		{/snippet}
	</svelte:boundary>
{/key}

<style>
	.bar {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px 24px;
		margin-bottom: 24px;
	}
	nav {
		display: flex;
		flex-wrap: wrap;
		gap: 4px;
	}
	nav a {
		padding: 6px 12px;
		border-radius: var(--radius-control);
		color: var(--ink-secondary);
		text-decoration: none;
		font-weight: 500;
	}
	nav a:hover {
		background: var(--surface-hover);
		color: var(--ink);
	}
	nav a[aria-current="page"] {
		background: var(--accent-subtle);
		color: var(--ink);
	}
	.files {
		margin-left: auto;
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}
	.file {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		padding: 3px 4px 3px 10px;
		font-size: 13px;
		border: 1px solid var(--line);
		border-radius: 999px;
		color: var(--ink-secondary);
	}
	.file button {
		border: 0;
		background: transparent;
		color: var(--ink-muted);
		cursor: pointer;
		font-size: 16px;
		line-height: 1;
		width: 24px;
		height: 24px;
		border-radius: 50%;
	}
	.file button:hover {
		background: var(--surface-hover);
		color: var(--ink);
	}
	.error {
		color: var(--failure-text);
		font-weight: 500;
	}
</style>
