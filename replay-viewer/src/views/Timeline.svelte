<script lang="ts">
  import { AreaChart, LineChart } from "layerchart";
  import Card from "../components/Card.svelte";
  import Legend from "../components/Legend.svelte";
  import { KINDS, bursts, kindColor, timeline, type TimelineMetric } from "../lib/analysis";
  import { bytes, clock, compact, count } from "../lib/format";
  import type { ReplayReport } from "../lib/model";

  let { report }: { report: ReplayReport } = $props();

  let metric = $state<TimelineMetric>("frames");

  const rows = $derived(timeline(report, metric));
  const present = $derived(KINDS.filter((kind) => report.tracks.some((track) => track.kind === kind)));
  const found = $derived(bursts(timeline(report, "frames")));
  const series = $derived(present.map((kind) => ({ key: kind, label: kind, value: kind, color: kindColor(kind) })));
  const valueFormat = $derived(metric === "frames" ? (value: number) => compact(value) : (value: number) => bytes(value));
  const perSecond = $derived(report.bucketNanos === 1e9 ? "per second" : `per ${report.bucketNanos / 1e9} s`);
  const annotations = $derived(found.map((burst) => ({
    type: "range" as const,
    layer: "below" as const,
    x: [burst.fromSeconds, burst.toSeconds],
    fill: "var(--burst)",
    label: "burst",
    labelPlacement: "top" as const,
    labelYOffset: 4,
  })));

  const windows = $derived((report.recording?.timeline ?? []).map((window) => ({
    seconds: window.startNanos / 1e9,
    median: window.msptMedian,
    p95: window.msptP95,
    max: window.msptMax,
  })));
  const msptSeries = [
    { key: "max", label: "max", value: "max", color: "var(--ink-muted)" },
    { key: "p95", label: "95th percentile", value: "p95", color: "var(--ink-secondary)" },
    { key: "median", label: "median", value: "median", color: "var(--accent)" },
  ];
  const time = (seconds: number) => clock(seconds * 1e9);
</script>

<div class="stack">
  <Card title={metric === "frames" ? `Frames ${perSecond}` : `Payload ${perSecond}`}>
    {#snippet actions()}
      <div class="segmented" role="group" aria-label="Measure">
        <button type="button" aria-pressed={metric === "frames"} onclick={() => (metric = "frames")}>Frames</button>
        <button type="button" aria-pressed={metric === "payloadBytes"} onclick={() => (metric = "payloadBytes")}>Bytes</button>
      </div>
    {/snippet}
    {#if rows.length === 0}
      <p class="muted">This replay holds no frames.</p>
    {:else}
      <Legend items={series.map((entry) => ({ label: entry.label, color: entry.color }))} />
      <div class="chart">
        <AreaChart data={rows} x="seconds" {series} seriesLayout="stack" brush {annotations}
                   props={{
                     xAxis: { format: time },
                     yAxis: { format: valueFormat },
                     area: { fillOpacity: 0.85, line: { strokeWidth: 1 } },
                     tooltip: { header: { format: time }, item: { format: valueFormat } },
                   }} />
      </div>
      <p class="hint">Drag across the chart to zoom; double-click to reset.
        {#if found.length}Bursts are buckets with at least four times the median frame count:
          {found.map((burst) => `${time(burst.fromSeconds)}–${time(burst.toSeconds)} (peak ${count(burst.peak)} frames)`).join(", ")}.{/if}</p>
    {/if}
  </Card>

  {#if windows.length}
    <Card title="Server tick time while recording (ms per tick, 10 s windows)">
      <Legend items={msptSeries.map((entry) => ({ label: entry.label, color: entry.color }))} />
      <div class="chart small">
        <LineChart data={windows} x="seconds" series={msptSeries}
                   props={{
                     xAxis: { format: time },
                     yAxis: { format: (value: number) => `${value} ms` },
                     spline: { strokeWidth: 2 },
                     tooltip: { header: { format: time }, item: { format: (value: number) => `${value.toFixed(1)} ms` } },
                   }} />
      </div>
      <p class="hint">50 ms is one tick at 20 TPS. Windows above it mean the server fell behind while it recorded.</p>
    </Card>
  {/if}
</div>

<style>
  .chart { height: 320px; }
  .chart.small { height: 220px; }
  .hint { font-size: 13px; margin: 12px 0 0; }
</style>
