<!-- The revisions of the metadata, newest first. -->
<script lang="ts">
  import { fieldName } from "../../lib/edit/display";
  import type { History } from "../../lib/edit/controller";
  import { dateTime } from "../../lib/format";
  import type { HistoryRevision } from "../../lib/generated/editor";

  let { history, current, disabled, ontake, onmore }: {
    history: History;
    /** The revision the form is based on. */
    current: number;
    disabled: boolean;
    ontake: (revision: HistoryRevision) => void;
    onmore: () => void;
  } = $props();
</script>

<ol>
  {#each history.revisions as revision (revision.revision)}
    <li>
      <details>
        <summary>
          <strong>Revision {revision.revision}</strong>
          {#if revision.revision === current}<span class="mark">current</span>{/if}
          <span class="muted">{dateTime(revision.timestamp)} · {revision.operation.toLowerCase()}</span>
        </summary>
        <dl>
          <dt>{fieldName("title")}</dt>
          <dd>{revision.title}</dd>
          <dt>{fieldName("description")}</dt>
          <dd>{#if revision.description}{revision.description}{:else}<span class="muted">empty</span>{/if}</dd>
          {#each Object.entries(revision.values) as [key, value] (key)}
            <dt class="mono">{key}</dt>
            <dd class="mono">{value}</dd>
          {/each}
          {#each revision.unreadable as key (key)}
            <dt class="mono">{key}</dt>
            <dd class="muted">cannot be read; taking this revision leaves it as it is</dd>
          {/each}
        </dl>
        <button class="button" type="button" {disabled} aria-label={`Take revision ${revision.revision} into the form`}
                onclick={() => ontake(revision)}>Take into form</button>
      </details>
    </li>
  {/each}
</ol>

{#if history.error}
  <p class="problem" role="alert">The history could not be read: {history.error}</p>
{/if}
{#if history.loading}
  <p class="muted" role="status">Reading the history ...</p>
{:else if history.next !== undefined}
  <div class="more"><button class="button" type="button" {disabled} onclick={onmore}>Load more</button></div>
{/if}

<style>
  ol { list-style: none; margin: 0; padding: 0; }
  li { border-top: 1px solid var(--line); }
  summary { cursor: pointer; padding: 10px 20px; }
  summary:hover { background: var(--surface-hover); }
  summary strong { margin-right: 8px; }
  summary .muted { margin-left: 8px; font-size: 13px; }
  .mark { font-size: 12px; padding: 0 8px; border-radius: 999px; background: var(--accent-subtle); }
  details[open] { padding-bottom: 12px; }
  dl { margin: 4px 20px 12px 34px; }
  dt { font-size: 12px; color: var(--ink-muted); overflow-wrap: anywhere; }
  dd { margin: 0 0 8px; white-space: pre-wrap; overflow-wrap: anywhere; max-height: 10em; overflow: auto; }
  details > .button { margin-left: 34px; }
  .more, p { padding: 12px 20px; margin: 0; border-top: 1px solid var(--line); }
  .problem { color: var(--failure-text); }
  .button:disabled { opacity: 0.5; cursor: default; }
</style>
