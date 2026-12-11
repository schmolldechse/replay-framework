<script lang="ts">
	// The frame around the views of a report: what is open and the views. The
	// views read the report from context; the overview says how it is doing.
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
	import { setReportContext } from "./report-context.ts";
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
	const views = $derived(
		viewsOf(documents).map((view) => ({
			label: view.label,
			icon: icons[view.id],
			href: viewHref(view.id, id, suffix),
			current: view.id === current
		}))
	);

	// Only rendered while there is a report.
	setReportContext(() => documents.report!.report);

	// A link or a file that holds a session dump only has no overview.
	onMount(() => {
		if (!documents.report) void goto(viewHref("playback", id, suffix), { replaceState: true });
	});
</script>

{#if report}
	<AppShell area="Diagnostics" {views}>
		{#snippet context()}
			<ShellFile kind="replay" value={report.replay.replayId} short={report.replay.replayId.slice(0, 8)} />
		{/snippet}
		{#snippet actions()}
			<ShellAction label="Open file" icon={FolderOpen} href="/" />
		{/snippet}

		<svelte:boundary>
			{@render children?.()}
			{#snippet failed()}
				<ViewError />
			{/snippet}
		</svelte:boundary>
	</AppShell>
{/if}
