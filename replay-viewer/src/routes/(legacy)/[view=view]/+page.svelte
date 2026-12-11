<script lang="ts">
	import { goto } from "$app/navigation";
	import { page } from "$app/state";
	import Workbench from "#lib/legacy/components/Workbench.svelte";
	import type { ViewId } from "#lib/views/navigation.ts";
	import { getWorkspace } from "#lib/workspace.svelte.ts";

	const workspace = getWorkspace();

	// Nothing is open after a reload: back to the start.
	$effect(() => {
		if (!workspace.open) void goto("/", { replaceState: true });
	});
</script>

<svelte:head><title>Replay diagnostics</title></svelte:head>

{#if workspace.open}
	<Workbench documents={workspace.documents} view={page.params.view as ViewId} onclose={(kind) => workspace.close(kind)} />
{/if}
