<script lang="ts">
  import { onDestroy, untrack } from "svelte";
  import Card from "../components/Card.svelte";
  import PacketDetail from "../components/inspect/PacketDetail.svelte";
  import PacketFilter from "../components/inspect/PacketFilter.svelte";
  import PacketList from "../components/inspect/PacketList.svelte";
  import { duration } from "../lib/format";
  import type { BrowseState } from "../lib/inspect/browse";
  import { InspectorClient } from "../lib/inspect/client";
  import { InspectionController, type InspectionState } from "../lib/inspect/controller";
  import { type InspectorLink, relayUrl } from "../lib/inspect/link";

  let { link }: { link: InspectorLink } = $props();

  let inspection = $state.raw<InspectionState>({ phase: "connecting" });
  let browse = $state.raw<BrowseState>({ rows: [], status: "idle", detailLoading: false });

  const controller = new InspectionController(
    () => untrack(() => InspectorClient.connect(link, { url: relayUrl(location.href, link.session) })),
    (state) => (inspection = state),
    (state) => (browse = state),
  );
  void controller.connect();
  onDestroy(() => controller.close());

  const overview = $derived(inspection.overview);
  const ended = $derived(inspection.phase === "ended");
  const track = $derived(overview?.tracks.find((entry) => entry.id === browse.filter?.track));
  const reconnectable = $derived(inspection.phase === "ended" && inspection.end === "CONNECTION_LOST");
</script>

<div class="stack">
  <div>
    <h2>Packet inspector</h2>
    {#if overview}
      <p>Replay <span class="mono">{overview.replayId}</span>, {duration(overview.durationNanos)}.
        Packets hold what players saw, chat, inventories and UUIDs included; anyone with this link can read them while the inspection is open.</p>
    {/if}
  </div>

  {#if inspection.phase === "connecting"}
    <p class="muted" role="status">Connecting to the server ...</p>
  {:else if ended}
    <div class="banner" role="alert">
      <span>{inspection.message}{overview ? " What was loaded stays here." : ""}</span>
      {#if reconnectable}<button class="button" type="button" onclick={() => controller.connect()}>Reconnect</button>{/if}
    </div>
  {/if}

  {#if overview}
    {#if overview.decodingUnavailable}
      <div class="banner">Fields are not shown: {overview.decodingUnavailable}.</div>
    {/if}
    {#if overview.tracks.some((entry) => entry.segments > 0)}
      <div class="panes">
        <div class="filter">
          <Card title="Filter">
            <PacketFilter {overview} filter={browse.filter} disabled={ended} onapply={(filter) => controller.browser.apply(filter)} />
          </Card>
        </div>
        <div class="list">
          <Card title="Packets" flush>
            <PacketList {browse} {track} disabled={ended}
                        onselect={(ref) => controller.browser.select(ref)}
                        onmore={() => controller.browser.more()}
                        onstop={() => controller.browser.stop()} />
          </Card>
        </div>
        <div class="detail">
          <Card>
            {#if browse.detail}
              <PacketDetail detail={browse.detail} />
            {:else if browse.detailLoading}
              <p class="muted" role="status">Reading the packet ...</p>
            {:else if browse.detailError}
              <p class="problem" role="alert">{browse.detailError}</p>
            {:else}
              <p class="muted">Choose a packet to see what it carries.</p>
            {/if}
          </Card>
        </div>
      </div>
    {:else}
      <p class="muted">This replay holds no packets.</p>
    {/if}
  {/if}
</div>

<style>
  .stack > div > p { margin: 0; }
  .panes { display: grid; gap: 16px; grid-template-columns: 280px minmax(0, 1fr) minmax(0, 420px); align-items: start; }
  .panes > div { min-width: 0; }
  .detail { position: sticky; top: 72px; max-height: calc(100vh - 96px); overflow: auto; }
  .banner {
    display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px;
    padding: 12px 16px; border-radius: var(--radius); border: 1px solid var(--warning); background: var(--surface-raised);
  }
  .problem { color: var(--failure-text); }
  @media (max-width: 1100px) {
    .panes { grid-template-columns: 280px minmax(0, 1fr); }
    .detail { grid-column: 1 / -1; position: static; max-height: none; }
  }
  @media (max-width: 700px) {
    .panes { grid-template-columns: minmax(0, 1fr); }
  }
</style>
