<script lang="ts">
	import { page } from "$app/state";
	import { keyOf } from "#lib/link.ts";
	import LinkedReport from "#lib/legacy/components/LinkedReport.svelte";

	const key = $derived(keyOf(page.url.hash));
</script>

<svelte:head><title>Report {page.params.id}</title></svelte:head>

{#if key}
	<svelte:boundary>
		<LinkedReport id={page.params.id ?? ""} {key} view={page.params.view as never} suffix={page.url.hash} />
		{#snippet pending()}<p class="muted" role="status">Fetching and decrypting the report ...</p>{/snippet}
		{#snippet failed(error)}<p class="error" role="alert">
				Report link: {(error as { body?: { message?: string } }).body?.message ??
					(error instanceof Error ? error.message : "could not be opened.")}
			</p>{/snippet}
	</svelte:boundary>
{:else}
	<p class="error" role="alert">
		Report link: the link has no key. Open it as it was shared, including everything after the #.
	</p>
{/if}
