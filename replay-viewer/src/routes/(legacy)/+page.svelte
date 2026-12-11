<script lang="ts">
	import DropZone from "#lib/legacy/components/DropZone.svelte";
	import { workspace } from "#lib/workspace.svelte.ts";
</script>

<svelte:head><title>Replay diagnostics</title></svelte:head>

<DropZone onfiles={(files) => workspace.read(files)} onexample={() => workspace.example()} error={workspace.error} />
