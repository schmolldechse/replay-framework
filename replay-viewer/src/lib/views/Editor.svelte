<script lang="ts">
  import { beforeNavigate } from "$app/navigation";
  import { onDestroy, untrack } from "svelte";
  import Card from "../components/Card.svelte";
  import ChangePanel from "../components/edit/ChangePanel.svelte";
  import MetadataForm from "../components/edit/MetadataForm.svelte";
  import RevisionList from "../components/edit/RevisionList.svelte";
  import { EditorClient } from "../edit/client";
  import { EditorController, type EditorState } from "../edit/controller";
  import { dirty } from "../edit/form";
  import { relayUrl, type SessionLink } from "../session/link";

  let { link }: { link: SessionLink } = $props();

  let editor = $state.raw<EditorState>({ phase: "connecting", saving: false, history: { revisions: [], loading: false } });

  const controller = new EditorController(
    () => untrack(() => EditorClient.connect(link, { url: relayUrl(location.href, link.session) })),
    (state) => (editor = state),
  );
  void controller.connect();
  onDestroy(() => controller.close());

  const form = $derived(editor.form);
  const locked = $derived(editor.phase !== "open");
  const reconnectable = $derived(editor.phase === "ended" && editor.end === "CONNECTION_LOST");

  // Leaving would lose edits that are not written yet.
  const unsaved = $derived(form !== undefined && dirty(form));

  beforeNavigate(({ cancel }) => {
    if (unsaved && !confirm("Close the editor? Edits that are not written yet are lost.")) cancel();
  });
</script>

<svelte:window onbeforeunload={(event) => { if (unsaved) event.preventDefault(); }} />

<div class="stack">
  <div>
    <h2>Metadata editor</h2>
    {#if form}
      <p>Replay <span class="mono">{form.base.replayId}</span>, revision {form.base.revision}.
        Anyone with this link can read the metadata and propose changes while the editor is open; only a confirmation on the server writes them.</p>
    {/if}
  </div>

  {#if editor.phase === "connecting"}
    <p class="muted" role="status">Connecting to the server ...</p>
  {:else if editor.phase === "ended"}
    <div class="banner" role="alert">
      <span>{editor.message}{form ? " What the form holds stays here to copy." : ""}</span>
      {#if reconnectable}<button class="button" type="button" onclick={() => controller.connect()}>Reconnect</button>{/if}
    </div>
  {/if}

  {#if form}
    <div class="panes">
      <Card title="Metadata">
        <MetadataForm {form} disabled={locked} saving={editor.saving}
                      onedit={(change) => controller.edit(change)} onsave={() => controller.save()} />
      </Card>
      <div class="side">
        <Card title="Change">
          <ChangePanel pending={editor.pending} notice={editor.notice} ended={locked} />
        </Card>
        <Card title="History" flush>
          <RevisionList history={editor.history} current={form.base.revision} disabled={locked}
                        ontake={(revision) => controller.take(revision)} onmore={() => controller.loadHistory()} />
        </Card>
      </div>
    </div>
  {/if}
</div>

<style>
  .stack > div > p { margin: 0; }
  .panes { display: grid; gap: 16px; grid-template-columns: minmax(0, 3fr) minmax(0, 2fr); align-items: start; }
  .side { display: flex; flex-direction: column; gap: 16px; min-width: 0; }
  .banner {
    display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px;
    padding: 12px 16px; border-radius: var(--radius); border: 1px solid var(--warning); background: var(--surface-raised);
  }
  @media (max-width: 900px) {
    .panes { grid-template-columns: minmax(0, 1fr); }
  }
</style>
