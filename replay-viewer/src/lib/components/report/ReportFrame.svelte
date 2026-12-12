<script lang="ts">
	// The frame around the views of a report and a session dump: what is open and
	// the views. The views read their document from context.
	import ChartGantt from "@lucide/svelte/icons/chart-gantt";
	import FolderOpen from "@lucide/svelte/icons/folder-open";
	import LayoutDashboard from "@lucide/svelte/icons/layout-dashboard";
	import Package from "@lucide/svelte/icons/package";
	import Play from "@lucide/svelte/icons/play";
	import Rows3 from "@lucide/svelte/icons/rows-3";
	import { onMount } from "svelte";
	import { goto } from "$app/navigation";
	import { type ViewId, viewsOf } from "../../views/navigation.ts";
	import AppShell from "../shell/AppShell.svelte";
	import ShellAction from "../shell/ShellAction.svelte";
	import ShellFile from "../shell/ShellFile.svelte";
	import ViewError from "../shell/ViewError.svelte";
	import { setReportContext, setSessionContext } from "./report-context.ts";
	import { viewHref } from "./helpers.ts";
	import type { ReportFrameProps } from "./types.ts";

	let { documents, id, suffix = "", current = "overview", children }: ReportFrameProps = $props();

	const icons: Record<ViewId, typeof Play> = {
		overview: LayoutDashboard,
		timeline: ChartGantt,
		segments: Rows3,
		packets: Package,
		playback: Play
	};

	const report = $derived(documents.report?.report);
	const session = $derived(documents.session?.session);
	const playback = $derived(current === "playback");
	/** Whether what the current view shows is there. */
	const shown = $derived(playback ? session !== undefined : report !== undefined);
	const views = $derived(
		viewsOf(documents).map((view) => ({
			label: view.label,
			icon: icons[view.id],
			href: viewHref(view.id, id, suffix),
			current: view.id === current
		}))
	);

	// A view is only rendered while its document is there.
	setReportContext(() => documents.report!.report);
	setSessionContext(() => ({
		session: documents.session!.session,
		replayMatches: report && report.replay.replayId === documents.session!.session.replay
	}));

	// A link or a file may hold only one of the two: then show a view it has.
	onMount(() => {
		if (!shown) void goto(viewHref(report ? "overview" : "playback", id, suffix), { replaceState: true });
	});
</script>

{#if report || session}
	<AppShell area="Diagnostics" {views}>
		{#snippet context()}
			{#if report}
				<!-- On a phone the playback view has room for the session only. -->
				<span data-file={playback && session ? "other" : undefined}>
					<ShellFile kind="replay" value={report.replay.replayId} short={report.replay.replayId.slice(0, 8)} />
				</span>
			{/if}
			{#if session && (playback || !report)}
				<ShellFile kind="session" value={session.session} short={session.session.slice(0, 8)} />
			{/if}
		{/snippet}
		{#snippet actions()}
			<ShellAction label="Open file" icon={FolderOpen} href="/" />
		{/snippet}

		<svelte:boundary>
			{#if shown}
				{@render children?.()}
			{/if}
			{#snippet failed()}
				<ViewError />
			{/snippet}
		</svelte:boundary>
	</AppShell>
{/if}

<style>
	@media (max-width: 40rem) {
		[data-file="other"] {
			display: none;
		}
	}
</style>
