<script lang="ts">
	import { page } from "$app/state";
	import PageError from "#lib/components/shell/PageError.svelte";
</script>

<svelte:head>
	<title>An error occurred · Replay</title>
	<meta name="robots" content="noindex, nofollow" />
</svelte:head>

<PageError status={page.status} incident={page.error?.incident} />
