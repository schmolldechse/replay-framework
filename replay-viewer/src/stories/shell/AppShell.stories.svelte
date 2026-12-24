<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { AppShell, ShellAction, ShellFile, ShellStatus } from "#lib/components/shell/index.ts";

	const { Story } = defineMeta({
		title: "Shell/AppShell",
		component: AppShell,
		parameters: {
			layout: "fullscreen",
			docs: {
				description: {
					component:
						"The frame of every page: a header with the identity, what is open and what can be done with it, below it the views, then the content. While the page scrolls, the views stay at the top; without views the header does. Below 640 px the views share the width with their icons above them."
				}
			}
		}
	});
</script>

<script lang="ts">
	import ChartGantt from "@lucide/svelte/icons/chart-gantt";
	import FolderOpen from "@lucide/svelte/icons/folder-open";
	import LayoutDashboard from "@lucide/svelte/icons/layout-dashboard";
	import Package from "@lucide/svelte/icons/package";
	import Play from "@lucide/svelte/icons/play";
	import RotateCcw from "@lucide/svelte/icons/rotate-ccw";
	import Rows3 from "@lucide/svelte/icons/rows-3";
	import WifiOff from "@lucide/svelte/icons/wifi-off";
	import type { ShellView } from "#lib/components/shell/index.ts";

	const replay = "d46fc04c-9b1e-4f7a-8c2d-5e0a1b3c7d90";

	let current = $state("overview");
	let connecting = $state(false);

	const views = $derived<ShellView[]>(
		(
			[
				["overview", "Overview", LayoutDashboard],
				["timeline", "Timeline", ChartGantt],
				["segments", "Segments", Rows3],
				["packets", "Packets", Package],
				["playback", "Playback", Play]
			] as const
		).map(([id, label, icon]) => ({ label, icon, href: `#${id}`, current: current === id }))
	);

	// Stories have no pages to go to: following a view only marks it.
	function follow(event: MouseEvent) {
		const link = (event.target as Element).closest("[data-shell-views] a");
		if (!link) return;
		event.preventDefault();
		current = link.getAttribute("href")!.slice(1);
	}
</script>

{#snippet lines(count: number)}
	{#each { length: count }, line (line)}
		<p class="border-line text-ink-secondary border-b py-3">Line {line + 1} of the content</p>
	{/each}
{/snippet}

<Story name="Diagnostics" asChild>
	<AppShell area="Diagnostics" {views} onclick={follow}>
		{#snippet context()}
			<ShellFile kind="report" value={replay} short="d46fc04c" />
			<ShellStatus variant="warning" label="2 warnings" />
		{/snippet}
		{#snippet actions()}
			<ShellAction label="Open file" icon={FolderOpen} />
		{/snippet}
		<h1>Overview</h1>
		{@render lines(30)}
	</AppShell>
</Story>

<Story name="Inspection" asChild>
	<AppShell area="Inspection" width="wide">
		{#snippet context()}
			<ShellFile kind="session" value="7f3a91c2-0d54-4b8e-a1f6-92c3d4e5f607" short="7f3a91c2" />
			<ShellStatus variant="success" label="Connected" />
		{/snippet}
		<h1>Packet inspector</h1>
		{@render lines(30)}
	</AppShell>
</Story>

<Story name="Connection lost" asChild>
	<AppShell area="Metadata Editor">
		{#snippet context()}
			<ShellFile kind="revision" value="7" />
			<ShellStatus variant="critical" label="Connection lost" icon={WifiOff} />
		{/snippet}
		{#snippet actions()}
			<ShellAction
				label="Reconnect"
				icon={RotateCcw}
				loading={connecting}
				loadingLabel="Connecting"
				onclick={() => (connecting = true)}
			/>
		{/snippet}
		<h1>Metadata editor</h1>
		{@render lines(6)}
	</AppShell>
</Story>

<Story name="Without area" asChild>
	<AppShell>
		<h1>Page not found</h1>
		<p>Nothing is open, so the header holds the identity alone.</p>
	</AppShell>
</Story>

<Story name="Long content" asChild>
	<AppShell area="Diagnostics" {views} onclick={follow}>
		{#snippet context()}
			<ShellFile value="a-recording-of-the-whole-season-final-round-three-overtime.rpl.report.json" />
			<ShellStatus variant="serious" label="12 stalls and 340 warnings" />
		{/snippet}
		{#snippet actions()}
			<ShellAction label="Open file" icon={FolderOpen} />
		{/snippet}
		{@render lines(4)}
	</AppShell>
</Story>
