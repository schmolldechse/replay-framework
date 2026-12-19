<script lang="ts">
	// Where the report of the views comes from: the store, opened with the key of
	// the link, or the files opened in this browser.
	import { onMount } from "svelte";
	import { goto } from "$app/navigation";
	import { page } from "$app/state";
	import { ReportFrame, ReportLoading } from "#lib/components/report/index.ts";
	import PageError from "#lib/components/shell/PageError.svelte";
	import { EnvelopeError, openEnvelope } from "#lib/envelope.ts";
	import { keyOf, LOCAL_REPORT } from "#lib/link.ts";
	import { LoadError, parse } from "#lib/load.ts";
	import { getReport } from "#lib/reports/reports.remote.ts";
	import type { Documents } from "#lib/views/navigation.ts";
	import { getWorkspace } from "#lib/workspace.svelte.ts";
	import type { LayoutProps } from "./$types";

	let { params, children }: LayoutProps = $props();

	const workspace = getWorkspace();
	const local = $derived(params.id === LOCAL_REPORT);
	// The route, not the address: the opened files are rerouted to these pages.
	const view = $derived(
		(["timeline", "segments", "packets", "playback"] as const).find((id) => page.route.id?.endsWith(`/${id}`)) ?? "overview"
	);
	const key = $derived(keyOf(page.url.hash));

	/**
	 * The documents of a link, or why its document cannot be shown. That reason is
	 * returned, not thrown: SvelteKit replaces a thrown error by a general one
	 * before the boundary sees it. A refusal of the store keeps its status.
	 */
	async function open(id: string, key: string): Promise<{ documents: Documents } | { problem: string }> {
		const bytes = await getReport(id);
		try {
			const loaded = parse(`report ${id}`, await openEnvelope(bytes, key));
			return {
				documents:
					loaded.kind === "report"
						? { report: { name: loaded.name, report: loaded.report } }
						: { session: { name: loaded.name, session: loaded.session } }
			};
		} catch (error) {
			if (error instanceof EnvelopeError || error instanceof LoadError) return { problem: error.message };
			throw error;
		}
	}

	// Nothing is open after a reload: back to the start.
	onMount(() => {
		if (local && !workspace.open) void goto("/", { replaceState: true });
	});
</script>

<svelte:head>
	<title>{local ? "Report · Replay" : `Report ${params.id} · Replay`}</title>
	<meta name="robots" content="noindex, nofollow" />
</svelte:head>

{#if local}
	{#if workspace.open}
		<ReportFrame documents={workspace.documents} id={params.id} current={view}>{@render children()}</ReportFrame>
	{/if}
{:else if key}
	{#key `${params.id} ${key}`}
		<svelte:boundary>
			{@const opened = await open(params.id, key)}
			{#if "problem" in opened}
				<PageError area="Diagnostics" subject="report" description={opened.problem} />
			{:else}
				<ReportFrame documents={opened.documents} id={params.id} suffix={page.url.hash} current={view}>
					{@render children()}
				</ReportFrame>
			{/if}

			{#snippet pending()}
				<ReportLoading />
			{/snippet}
			{#snippet failed(error)}
				<PageError area="Diagnostics" subject="report" status={(error as App.Error).status} />
			{/snippet}
		</svelte:boundary>
	{/key}
{:else}
	<PageError
		area="Diagnostics"
		subject="report"
		description="This link has no key. Open it as it was shared, including everything after the #."
	/>
{/if}
