<script lang="ts">
  import type { PacketField } from "../../lib/generated/inspector";
  import Self from "./FieldTree.svelte";

  let { field, depth = 0, expand = false }: { field: PacketField; depth?: number; expand?: boolean } = $props();
</script>

{#if field.children.length}
  <details open={expand || depth < 2}>
    <summary>
      <span class="name">{field.name}</span>
      <span class="type">{field.type}</span>
      {#if field.value !== undefined}<span class="value">{field.value}</span>{/if}
      <span class="type">({field.children.length})</span>
    </summary>
    <div class="children">
      {#each field.children as child, index (index)}
        <Self field={child} depth={depth + 1} {expand} />
      {/each}
      {#if field.truncated}<p class="cut">Parts of this field were left out.</p>{/if}
    </div>
  </details>
{:else}
  <div class="leaf">
    <span class="name">{field.name}</span>
    <span class="type">{field.type}</span>
    <span class="value">{field.value ?? "–"}</span>
    {#if field.truncated}<span class="cut">cut</span>{/if}
  </div>
{/if}

<style>
  summary, .leaf { font-family: var(--mono); font-size: 12.5px; padding: 2px 0; overflow-wrap: anywhere; }
  summary { cursor: pointer; }
  .leaf { padding-left: 14px; }
  .children { margin-left: 5px; padding-left: 8px; border-left: 1px solid var(--grid); }
  .name { font-weight: 600; margin-right: 6px; }
  .type { color: var(--ink-muted); margin-right: 6px; }
  .value { white-space: pre-wrap; }
  .cut { color: var(--ink-muted); font-size: 12px; margin: 2px 0 2px 14px; }
</style>
