<script lang="ts">
  import Card from "../components/Card.svelte";
  import DataTable, { type Column } from "../components/DataTable.svelte";
  import StatTile from "../components/StatTile.svelte";
  import Status from "../components/Status.svelte";
  import { DENSE_FRAMES_PER_TICK, KINDS, SLOW_DECODE_MICROS, kindColor, segmentRows, type SegmentRow } from "../lib/analysis";
  import { bytes, clock, count, duration } from "../lib/format";
  import type { ReplayReport, TrackKind } from "../lib/model";

  let { report }: { report: ReplayReport } = $props();

  let kind = $state<TrackKind | "ALL">("ALL");
  let outliersOnly = $state(false);

  const all = $derived(segmentRows(report));
  const rows = $derived(all.filter((row) => (kind === "ALL" || row.kind === kind) && (!outliersOnly || row.slow || row.dense)));
  const slowest = $derived(all.reduce<SegmentRow | undefined>((best, row) => ((row.decodeMicros ?? 0) > (best?.decodeMicros ?? -1) ? row : best), undefined));
  const densest = $derived(all.reduce<SegmentRow | undefined>((best, row) => (row.peakFramesPerTick > (best?.peakFramesPerTick ?? -1) ? row : best), undefined));
  const largest = $derived(all.reduce<SegmentRow | undefined>((best, row) => (row.storedBytes > (best?.storedBytes ?? -1) ? row : best), undefined));
  const flagged = $derived(all.filter((row) => row.slow || row.dense).length);

  const columns: Column<SegmentRow>[] = [
    { key: "track", label: "Track", sort: (row) => row.track },
    { key: "ordinal", label: "#", numeric: true, sort: (row) => row.ordinal },
    { key: "start", label: "Start", numeric: true, sort: (row) => row.startNanos },
    { key: "length", label: "Length", numeric: true, sort: (row) => row.durationNanos },
    { key: "frames", label: "Frames", numeric: true, sort: (row) => row.frames },
    { key: "payload", label: "Payload", numeric: true, sort: (row) => row.payloadBytes },
    { key: "stored", label: "Stored", numeric: true, sort: (row) => row.storedBytes },
    { key: "peak", label: "Peak frames / tick", numeric: true, sort: (row) => row.peakFramesPerTick },
    { key: "decode", label: "Decode", numeric: true, sort: (row) => row.decodeMicros ?? -1 },
    { key: "status", label: "Status" },
  ];
</script>

<div class="stack">
  <div class="tiles">
    <StatTile label="Segments" value={count(all.length)} note={`${flagged} slow or dense`} tone={flagged ? "bad" : "neutral"} />
    {#if slowest?.decodeMicros !== undefined}
      <StatTile label="Slowest decode" value={duration(slowest.decodeMicros * 1000)} note={`${slowest.track} #${slowest.ordinal}`} />
    {/if}
    {#if densest}
      <StatTile label="Densest tick" value={count(densest.peakFramesPerTick)} unit="frames" note={`${densest.track} #${densest.ordinal}`} />
    {/if}
    {#if largest}
      <StatTile label="Largest segment" value={bytes(largest.storedBytes)} note={`${largest.track} #${largest.ordinal}`} />
    {/if}
  </div>

  <Card title="Segments" flush>
    {#snippet actions()}
      <label class="check"><input type="checkbox" bind:checked={outliersOnly} /> Only slow or dense</label>
      <select bind:value={kind} aria-label="Track kind">
        <option value="ALL">All track kinds</option>
        {#each KINDS as option (option)}<option value={option}>{option}</option>{/each}
      </select>
    {/snippet}
    <DataTable {rows} {columns} initialSort={{ key: "decode", descending: true }}
               rowClass={(row) => (row.slow || row.dense ? "outlier" : "")} caption="Segments of every track">
      {#snippet row(segment)}
        <td><span class="swatch" style:background={kindColor(segment.kind)}></span>{segment.track}</td>
        <td class="num">{segment.ordinal}</td>
        <td class="num">{clock(segment.startNanos)}</td>
        <td class="num">{duration(segment.durationNanos)}</td>
        <td class="num">{count(segment.frames)}</td>
        <td class="num">{bytes(segment.payloadBytes)}</td>
        <td class="num">{bytes(segment.storedBytes)}</td>
        <td class="num">{count(segment.peakFramesPerTick)}</td>
        <td class="num">{segment.decodeMicros === undefined ? "–" : duration(segment.decodeMicros * 1000)}</td>
        <td>
          {#if segment.slow}<Status tone="stall" label="Slow" />
          {:else if segment.dense}<Status tone="warning" label="Dense" />
          {:else}<Status tone="healthy" label="OK" />{/if}
        </td>
      {/snippet}
    </DataTable>
    <p class="hint">Slow: decoding takes {duration(SLOW_DECODE_MICROS * 1000)} or more, which a seek into the segment
      waits for. Dense: a single tick holds {count(DENSE_FRAMES_PER_TICK)} frames or more.</p>
  </Card>
</div>

<style>
  .swatch { display: inline-block; width: 8px; height: 8px; border-radius: 2px; margin-right: 8px; vertical-align: 1px; }
  .check { display: inline-flex; align-items: center; gap: 6px; font-size: 13px; color: var(--ink-secondary); }
  .hint { font-size: 13px; margin: 0; padding: 12px 20px 16px; }
</style>
