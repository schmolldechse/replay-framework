<script lang="ts">
	// The link of an inspection: without its key there is nothing to open, and
	// another link starts over.
	import { page } from "$app/state";
	import PageError from "#lib/components/shell/PageError.svelte";
	import { keyOf } from "#lib/link.ts";
	import type { LayoutProps } from "./$types";

	let { params, children }: LayoutProps = $props();

	const key = $derived(keyOf(page.url.hash));
</script>

<svelte:head>
	<title>Inspector · Replay</title>
	<meta name="robots" content="noindex, nofollow" />
</svelte:head>

{#if key}
	{#key `${params.session} ${key}`}
		{@render children()}
	{/key}
{:else}
	<PageError area="Inspector" description="This link has no key. Open it as it was shared, including everything after the #." />
{/if}
