<script lang="ts">
	import "../app.css";
	import { setWorkspace, Workspace } from "#lib/workspace.svelte.ts";

	let { children } = $props();

	setWorkspace(new Workspace());
</script>

{@render children()}
