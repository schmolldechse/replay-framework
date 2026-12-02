<script lang="ts">
  import Card from "../components/Card.svelte";
  import DataTable, { type Column } from "../components/DataTable.svelte";
  import Legend from "../components/Legend.svelte";
  import StatTile from "../components/StatTile.svelte";
  import Status from "../components/Status.svelte";
  import { kindColor, kindTotals, totals, trackName } from "../lib/analysis";
  import { bytes, compact, count, duration, percent } from "../lib/format";
  import type { ReplayReport, TrackReport } from "../lib/model";

  let { report }: { report: ReplayReport } = $props();

  const sums = $derived(totals(report));
  const kinds = $derived(kindTotals(report).filter((kind) => kind.tracks > 0));
  const errors = $derived(report.verification.findings.filter((finding) => finding.severity === "ERROR"));
  const warnings = $derived(report.verification.findings.filter((finding) => finding.severity === "WARNING"));
  const playable = $derived(report.requirements.formatReadable && report.requirements.unknownRequiredFeatures.length === 0);
  const environment = $derived(Object.entries(report.recording?.environment ?? {}));
  const limits = $derived(report.recording?.limits);
  const health = $derived(report.recording?.health);

  const columns: Column<TrackReport>[] = [
    { key: "track", label: "Track", sort: (track) => trackName(track) },
    { key: "kind", label: "Kind", sort: (track) => track.kind },
    { key: "frames", label: "Frames", numeric: true, sort: (track) => track.frames },
    { key: "payload", label: "Payload", numeric: true, sort: (track) => track.payloadBytes },
    { key: "stored", label: "Stored", numeric: true, sort: (track) => track.storedBytes },
    { key: "segments", label: "Segments", numeric: true, sort: (track) => track.segments.length },
    { key: "peak", label: "Peak frames / tick", numeric: true, sort: (track) => track.peakFramesPerTick },
  ];

  const limitLabels: Record<string, (value: number) => string> = {
    maxSegmentBytes: bytes,
    maxSegmentDurationNanos: duration,
    maxQueueBytes: bytes,
    checkpointIntervalNanos: duration,
  };
  const LABELS: Record<string, string> = {
    framework: "Framework", adapterId: "Adapter", protocolVersion: "Protocol", payloadVersion: "Payload version",
    minecraftVersion: "Minecraft", server: "Server", java: "Java", os: "OS",
  };
  const words = (key: string) =>
    LABELS[key] ?? key.replace(/([A-Z])/g, " $1").replace(/ (Nanos|Bytes)$/, "").toLowerCase();
</script>

<div class="stack">
  <div class="tiles">
    <StatTile label="Duration" value={duration(report.replay.durationNanos)} />
    <StatTile label="Frames" value={compact(sums.frames)} note={`${count(sums.frames)} in ${report.tracks.length} tracks`} />
    <StatTile label="Stored" value={bytes(report.replay.storedBytes)}
              note={`${percent(report.replay.storedBytes, sums.payloadBytes)} of ${bytes(sums.payloadBytes)} payload`} />
    <StatTile label="Segments" value={count(sums.segments)} note={`${count(report.verification.checkpoints)} checkpoints`} />
    <StatTile label="Peak frames per tick" value={count(sums.peakFramesPerTick)} />
    <StatTile label="Verification" value={errors.length ? `${errors.length}` : "OK"} unit={errors.length ? (errors.length === 1 ? "error" : "errors") : ""}
              note={warnings.length ? `${warnings.length} warnings` : `${count(report.verification.files)} files checked`}
              tone={errors.length ? "bad" : "good"} />
  </div>

  <div class="cards">
    <Card title="Compatibility">
      <dl>
        <dt>Playback</dt>
        <dd>{#if playable}<Status tone="healthy" label="Readable by this format version" />{:else}<Status tone="failure" label="Cannot be played" />{/if}</dd>
        <dt>Adapter</dt><dd class="mono">{report.requirements.adapterId ?? "–"}</dd>
        <dt>Protocol</dt><dd>{report.requirements.protocolVersion ?? "–"}</dd>
        <dt>Payload version</dt><dd>{report.requirements.payloadVersion ?? "–"}</dd>
        <dt>Container format</dt><dd>{report.replay.format}</dd>
        <dt>Features</dt>
        <dd>{[...report.replay.requiredFeatures.map((f) => `${f} (required)`), ...report.replay.optionalFeatures].join(", ") || "none"}</dd>
        {#if report.requirements.unknownRequiredFeatures.length}
          <dt>Unknown</dt><dd class="bad">{report.requirements.unknownRequiredFeatures.join(", ")}</dd>
        {/if}
      </dl>
    </Card>

    <Card title="Recorded on">
      {#if environment.length}
        <dl>
          {#each environment.filter(([key]) => key !== "registryFingerprint") as [key, value] (key)}
            <dt>{words(key)}</dt><dd class:mono={typeof value === "string" && value.includes(":")}>{value}</dd>
          {/each}
        </dl>
      {:else}
        <p class="muted">This replay was recorded without diagnostics.</p>
      {/if}
    </Card>

    {#if limits || health}
      <Card title="Limits and health">
        <dl>
          {#each Object.entries(limits ?? {}) as [key, value] (key)}
            <dt>{words(key)}</dt><dd>{(limitLabels[key] ?? count)(value)}</dd>
          {/each}
          {#if health}
            <dt>queue peak</dt><dd>{bytes(health.queuePeakBytes ?? 0)} of {bytes(health.queueLimitBytes ?? 0)}</dd>
            <dt>out of scope</dt><dd>{count(health.outOfScope ?? 0)}</dd>
            <dt>copies merged</dt><dd>{count(health.recipientCopiesMerged ?? 0)}</dd>
          {/if}
        </dl>
      </Card>
    {/if}
  </div>

  <Card title="Tracks" flush>
    <div class="legend"><Legend items={kinds.map((kind) => ({ label: kind.kind, color: kindColor(kind.kind), value: `${kind.tracks} · ${compact(kind.frames)} frames` }))} /></div>
    <DataTable rows={report.tracks} {columns} initialSort={{ key: "frames", descending: true }} caption="Tracks of the replay">
      {#snippet row(track)}
        <td><span class="swatch" style:background={kindColor(track.kind)}></span>{trackName(track)}</td>
        <td class="secondary">{track.kind}</td>
        <td class="num">{count(track.frames)}</td>
        <td class="num">{bytes(track.payloadBytes)}</td>
        <td class="num">{bytes(track.storedBytes)}</td>
        <td class="num">{track.segments.length}</td>
        <td class="num">{count(track.peakFramesPerTick)}</td>
      {/snippet}
    </DataTable>
  </Card>

  {#if report.verification.findings.length}
    <Card title="Findings">
      <ul class="findings">
        {#each report.verification.findings as finding, index (index)}
          <li>
            <Status tone={finding.severity === "ERROR" ? "failure" : "warning"} label={finding.severity === "ERROR" ? "Error" : "Warning"} />
            <code>{finding.path}</code>
            <span>{finding.message}</span>
          </li>
        {/each}
      </ul>
    </Card>
  {/if}
</div>

<style>
  dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; font-size: 13px; }
  dt { color: var(--ink-secondary); }
  dt::first-letter { text-transform: uppercase; }
  dd { margin: 0; overflow-wrap: anywhere; }
  .bad { color: var(--failure-text); }
  .legend { padding: 0 20px; }
  .swatch { display: inline-block; width: 8px; height: 8px; border-radius: 2px; margin-right: 8px; vertical-align: 1px; }
  .findings { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 8px; font-size: 13px; }
  .findings li { display: flex; flex-wrap: wrap; gap: 8px 12px; align-items: center; }
</style>
