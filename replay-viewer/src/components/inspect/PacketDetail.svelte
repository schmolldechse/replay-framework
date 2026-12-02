<script lang="ts">
  import { bytes, count } from "../../lib/format";
  import type { PacketDetail } from "../../lib/generated/inspector";
  import { search } from "../../lib/inspect/fields";
  import { precise } from "../../lib/inspect/time";
  import FieldTree from "./FieldTree.svelte";
  import HexView from "./HexView.svelte";

  let { detail }: { detail: PacketDetail } = $props();

  let tab = $state<"fields" | "bytes">("fields");
  let query = $state("");
  let copied = $state<"yes" | "no">();

  const packet = $derived(detail.summary);
  const found = $derived(detail.fields ? search(detail.fields, query) : undefined);

  // Another packet starts with a fresh answer to the copy button.
  $effect(() => {
    void detail;
    copied = undefined;
  });

  async function copy() {
    try {
      await navigator.clipboard.writeText(JSON.stringify(detail, null, 2));
      copied = "yes";
    } catch {
      copied = "no";
    }
  }
</script>

<h3 class="mono">{packet.name}</h3>
<dl>
  <dt>Time</dt><dd>{precise(packet.elapsedNanos)}</dd>
  <dt>Tick</dt><dd>{count(packet.serverTick)}, number {count(packet.sequence)}</dd>
  <dt>Type</dt><dd>ID {packet.packetId}{packet.disposition ? `, ${packet.disposition}` : ""}</dd>
  <dt>Payload</dt><dd>{bytes(packet.payloadBytes)}</dd>
  <dt>World</dt><dd class="mono">{detail.world ?? "–"}</dd>
  <dt>Position</dt><dd>track {packet.ref.track}, segment {packet.ref.segment}, frame {packet.ref.frame}</dd>
</dl>

<div class="toolbar">
  <div class="segmented" role="group" aria-label="Contents">
    <button type="button" aria-pressed={tab === "fields"} onclick={() => (tab = "fields")}>Fields</button>
    <button type="button" aria-pressed={tab === "bytes"} onclick={() => (tab = "bytes")}>Bytes</button>
  </div>
  <span class="spacer"></span>
  <button class="button" type="button" onclick={copy} title="Copies this packet, which may hold chat, inventories or UUIDs">
    {copied === "yes" ? "Copied" : copied === "no" ? "Copying failed" : "Copy as JSON"}
  </button>
</div>

{#if tab === "bytes"}
  {#key packet.ref}
    <HexView payload={detail.payload} truncated={detail.payloadTruncated} total={packet.payloadBytes} />
  {/key}
{:else if detail.fields}
  <input type="search" bind:value={query} placeholder="Search fields" aria-label="Search fields" />
  {#if found}
    {#key `${packet.ref.segment}/${packet.ref.frame}/${query}`}
      <FieldTree field={found} expand={!!query.trim()} />
    {/key}
  {:else}
    <p class="muted">No field matches.</p>
  {/if}
{:else}
  <p>This packet is not decoded: {detail.undecoded ?? "no reason given"}. Its bytes are shown under <em>Bytes</em>.</p>
{/if}

<style>
  h3 { overflow-wrap: anywhere; }
  dl { display: grid; grid-template-columns: auto 1fr; gap: 2px 14px; margin: 0 0 14px; font-size: 13px; }
  dt { color: var(--ink-muted); }
  dd { margin: 0; overflow-wrap: anywhere; font-variant-numeric: tabular-nums; }
  input {
    width: 100%; font: inherit; color: var(--ink); background: var(--surface-raised); margin-bottom: 8px;
    border: 1px solid var(--line-strong); border-radius: var(--radius); padding: 5px 8px; min-height: 34px;
  }
</style>
