<script lang="ts">
  import { BarChart } from "layerchart";
  import Card from "../components/Card.svelte";
  import DataTable, { type Column } from "../components/DataTable.svelte";
  import { packets, trackName, type PacketRow } from "../lib/analysis";
  import { bytes, compact, count, percent, shortName } from "../lib/format";
  import type { ReplayReport } from "../lib/model";

  let { report }: { report: ReplayReport } = $props();

  const TOP = 15;
  let measure = $state<"frames" | "payloadBytes">("frames");
  let trackId = $state<number | "ALL">("ALL");

  const selected = $derived(trackId === "ALL" ? report.tracks : report.tracks.filter((track) => track.id === trackId));
  const rows = $derived(packets(selected, measure));
  const total = $derived(rows.reduce((sum, row) => sum + row[measure], 0));
  const top = $derived(rows.slice(0, TOP).map((row) => ({ ...row, label: shortName(row.name) })));
  const format = $derived(measure === "frames" ? compact : bytes);
  const tracks = $derived([...report.tracks].sort((a, b) => b.frames - a.frames));

  const columns: Column<PacketRow>[] = [
    { key: "name", label: "Packet", sort: (row) => row.name },
    { key: "frames", label: "Frames", numeric: true, sort: (row) => row.frames },
    { key: "payload", label: "Payload", numeric: true, sort: (row) => row.payloadBytes },
    { key: "share", label: "Share", numeric: true, sort: (row) => row[measure] },
  ];
</script>

<div class="stack">
  <Card title={`Top ${Math.min(TOP, rows.length)} packet types by ${measure === "frames" ? "frames" : "payload"}`}>
    {#snippet actions()}
      <select bind:value={trackId} aria-label="Track">
        <option value="ALL">All tracks</option>
        {#each tracks as track (track.id)}
          <option value={track.id}>{trackName(track)} ({track.kind})</option>
        {/each}
      </select>
      <div class="segmented" role="group" aria-label="Measure">
        <button type="button" aria-pressed={measure === "frames"} onclick={() => (measure = "frames")}>Frames</button>
        <button type="button" aria-pressed={measure === "payloadBytes"} onclick={() => (measure = "payloadBytes")}>Bytes</button>
      </div>
    {/snippet}
    {#if top.length}
      <div class="chart" style:height={`${Math.max(120, top.length * 26 + 40)}px`}>
        <BarChart data={top} y="label" x={measure} orientation="horizontal"
                  padding={{ left: 210, bottom: 24, right: 12 }}
                  props={{
                    xAxis: { format },
                    bars: { radius: 3, fill: "var(--track-global)" },
                    tooltip: { item: { format } },
                  }} />
      </div>
    {:else}
      <p class="muted">This track holds no packets.</p>
    {/if}
  </Card>

  <Card title="All packet types" flush>
    <DataTable {rows} {columns} initialSort={{ key: measure === "frames" ? "frames" : "payload", descending: true }} caption="Packet types">
      {#snippet row(packet)}
        <td class="mono">{packet.name}</td>
        <td class="num">{count(packet.frames)}</td>
        <td class="num">{bytes(packet.payloadBytes)}</td>
        <td class="num">{percent(packet[measure], total)}</td>
      {/snippet}
    </DataTable>
  </Card>
</div>
