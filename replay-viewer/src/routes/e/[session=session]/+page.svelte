<script lang="ts">
  import { page } from "$app/state";
  import { keyOf } from "#lib/link.ts";
  import Editor from "#lib/views/Editor.svelte";

  const key = $derived(keyOf(page.url.hash));
  const session = $derived(page.params.session ?? "");
</script>

<svelte:head><title>Metadata editor</title></svelte:head>

{#if key}
  {#key `${session}${key}`}<Editor link={{ session, key }} />{/key}
{:else}
  <p class="error" role="alert">The link has no key. Open it as it was shared, including everything after the #.</p>
{/if}
