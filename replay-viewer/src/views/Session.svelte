<script lang="ts">
  import Card from "../components/Card.svelte";
  import StatTile from "../components/StatTile.svelte";
  import Status, { type Tone } from "../components/Status.svelte";
  import { bytes, clock, compact, count, duration, percent } from "../lib/format";
  import type { SessionDump, Timing } from "../lib/model";

  let { session, replayMatches }: { session: SessionDump; replayMatches?: boolean } = $props();

  const metrics = $derived(session.metrics);
  const snapshot = $derived(session.snapshot);
  const health = $derived<{ tone: Tone; label: string }>(
    metrics.buffering.stalls > 0
      ? { tone: "stall", label: `${metrics.buffering.stalls} ${metrics.buffering.stalls === 1 ? "stall" : "stalls"}` }
      : metrics.segments.reloadsAfterEviction > 0
        ? { tone: "warning", label: "Reloads after eviction" }
        : { tone: "healthy", label: "Healthy" });
  const timings = $derived<[string, Timing][]>([
    ["Segment load", metrics.segments.load],
    ["Segment decode", metrics.segments.decode],
    ["Buffer insert", metrics.segments.insert],
    ["Frame query", metrics.scheduler.query],
  ]);
  const position = $derived(snapshot.duration > 0 ? snapshot.position / snapshot.duration : 0);
  const aheadEnd = $derived(snapshot.duration > 0 ? Math.min(1, (snapshot.position + snapshot.bufferedAhead) / snapshot.duration) : 0);
  const behindStart = $derived(snapshot.duration > 0 ? Math.max(0, (snapshot.position - snapshot.bufferedBehind) / snapshot.duration) : 0);
  const memory = $derived(metrics.buffer.budgetBytes > 0 ? metrics.buffer.accountedBytes / metrics.buffer.budgetBytes : 0);
</script>

<div class="stack">
  <Card>
    <div class="head">
      <div>
        <h2>Playback session</h2>
        <p class="muted">Captured {session.capturedAt.slice(0, 19).replace("T", " ")} UTC · replay <code>{session.replay}</code>
          {#if replayMatches === false}<span class="bad"> · not the replay of the open report</span>{/if}</p>
      </div>
      <Status tone={health.tone} label={health.label} />
    </div>
    <div class="track" role="img"
         aria-label={`Position ${clock(snapshot.position)} of ${clock(snapshot.duration)}, buffered ${duration(snapshot.bufferedAhead)} ahead`}>
      <div class="buffered" style:left={`${behindStart * 100}%`} style:width={`${(aheadEnd - behindStart) * 100}%`}></div>
      <div class="played" style:width={`${position * 100}%`}></div>
      <div class="head-marker" style:left={`${position * 100}%`}></div>
    </div>
    <div class="track-labels">
      <span>{clock(snapshot.position)} / {clock(snapshot.duration)} · {snapshot.status.toLowerCase()} at {snapshot.speed.toLowerCase()} speed</span>
      <span>buffered {duration(snapshot.bufferedBehind)} behind, {duration(snapshot.bufferedAhead)} ahead</span>
    </div>
  </Card>

  <div class="tiles">
    <StatTile label="Longest stall" value={duration(metrics.buffering.longest)}
              note={`${metrics.buffering.episodes} buffering episodes, ${duration(metrics.buffering.total)} in total`}
              tone={metrics.buffering.stalls ? "bad" : "neutral"} />
    <StatTile label="Frames sent" value={compact(metrics.scheduler.framesEmitted)}
              note={`${count(Math.round(metrics.scheduler.framesPerSecond))} per second now`} />
    <StatTile label="Segment loads" value={count(metrics.segments.loads)}
              note={`${metrics.segments.fetched} fetched from storage, ${metrics.segments.evictions} evicted`} />
    <StatTile label="Reloads after eviction" value={count(metrics.segments.reloadsAfterEviction)}
              tone={metrics.segments.reloadsAfterEviction ? "bad" : "good"}
              note={metrics.segments.reloadsAfterEviction ? "evicted too early" : "none"} />
    <StatTile label="Session open" value={duration(metrics.open)} />
  </div>

  <div class="cards">
    <Card title="Timings in the last minute">
      <div class="wrap">
        <table>
          <thead>
            <tr><th></th><th class="num">Count</th><th class="num">Median</th><th class="num">95th</th><th class="num">Max</th></tr>
          </thead>
          <tbody>
            {#each timings as [label, timing] (label)}
              <tr>
                <th scope="row">{label}</th>
                <td class="num">{count(timing.lastMinute.count)}</td>
                <td class="num">{duration(timing.lastMinute.median)}</td>
                <td class="num">{duration(timing.lastMinute.p95)}</td>
                <td class="num">{duration(timing.lastMinute.max)}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
      <p class="hint">Measured in the minute before the dump; frame queries keep their latest 65,536 samples. Totals since the session opened:
        {timings.map(([label, timing]) => `${label.toLowerCase()} ${count(timing.total)}`).join(", ")}.</p>
    </Card>

    <Card title="Memory">
      <div class="meter" role="meter" aria-valuemin={0} aria-valuemax={metrics.buffer.budgetBytes} aria-valuenow={metrics.buffer.accountedBytes}
           aria-label="Buffer memory">
        <div style:width={`${Math.min(1, memory) * 100}%`}></div>
      </div>
      <p class="meter-label"><b>{bytes(metrics.buffer.accountedBytes)}</b> of {bytes(metrics.buffer.budgetBytes)} budget
        ({percent(metrics.buffer.accountedBytes, metrics.buffer.budgetBytes)})</p>
      <dl>
        <dt>Resident segments</dt><dd>{count(metrics.buffer.residentSegments)}</dd>
        <dt>Resident frames</dt><dd>{count(metrics.buffer.residentFrames)}</dd>
        <dt>Outbound queue</dt><dd>{count(metrics.outbound.depth)} now, peak {count(metrics.outbound.peak)}</dd>
        <dt>Scheduler lag</dt><dd>{count(metrics.scheduler.lag)}</dd>
        <dt>GC</dt><dd>{count(metrics.gc.collections)} collections, {duration(metrics.gc.pause)} paused</dd>
      </dl>
    </Card>
  </div>
</div>

<style>
  .head { display: flex; flex-wrap: wrap; gap: 12px; align-items: flex-start; justify-content: space-between; margin-bottom: 16px; }
  .head p { margin: 0; font-size: 13px; }
  .bad { color: var(--failure-text); }
  .track { position: relative; height: 10px; border-radius: 5px; background: var(--surface-sunken); border: 1px solid var(--line); }
  .buffered { position: absolute; top: 0; bottom: 0; background: var(--accent-subtle); border-radius: 5px; }
  .played { position: absolute; left: 0; top: 0; bottom: 0; background: var(--accent); border-radius: 5px; opacity: 0.85; }
  .head-marker { position: absolute; top: -4px; width: 4px; height: 16px; margin-left: -2px; border-radius: 2px; background: var(--ink); }
  .track-labels { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 8px; margin-top: 8px; font-size: 13px; color: var(--ink-secondary); font-variant-numeric: tabular-nums; }
  .wrap { overflow-x: auto; }
  table { width: 100%; border-collapse: collapse; font-size: 13px; }
  th, td { padding: 7px 10px; border-bottom: 1px solid var(--grid); text-align: left; white-space: nowrap; }
  thead th { color: var(--ink-secondary); font-weight: 500; }
  tbody th { font-weight: 500; }
  .hint { font-size: 13px; margin: 12px 0 0; }
  .meter { height: 12px; border-radius: 6px; background: var(--surface-sunken); border: 1px solid var(--line); overflow: hidden; }
  .meter div { height: 100%; background: var(--accent); }
  .meter-label { font-size: 13px; margin: 8px 0 12px; }
  dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; font-size: 13px; }
  dt { color: var(--ink-secondary); }
  dd { margin: 0; font-variant-numeric: tabular-nums; }
</style>
