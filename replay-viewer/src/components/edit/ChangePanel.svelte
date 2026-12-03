<!-- What became of the last save: the change that waits for its confirmation on
     the server, with the command that confirms it, or the word of how it went. -->
<script lang="ts">
  import { fieldName } from "../../lib/edit/display";
  import type { Notice } from "../../lib/edit/controller";
  import type { Proposal } from "../../lib/generated/editor";

  let { pending, notice, ended }: { pending?: Proposal; notice?: Notice; ended: boolean } = $props();

  const command = $derived(pending ? `/replay edit apply ${pending.code}` : "");
  /** The command last copied; a newer code is not copied yet. */
  let copied = $state<string>();

  async function copy() {
    const text = command;
    try {
      await navigator.clipboard.writeText(text);
      copied = text;
    } catch {
      // Without the clipboard the command can still be selected.
    }
  }
</script>

{#if notice}
  <p class={`notice ${notice.tone}`} role="status">{notice.text}</p>
{/if}

{#if pending}
  <div class="pending">
    <p role="status">
      {#if ended}
        This change waited for its confirmation when the connection was lost. Reconnect to learn what became of it.
      {:else}
        Waiting for your confirmation. Run this in game or on the console; it shows the change once more before writing it.
      {/if}
    </p>
    <div class="command">
      <code>{command}</code>
      <button class="button" type="button" onclick={copy}>{copied === command ? "Copied" : "Copy"}</button>
    </div>
    <ul>
      {#each pending.changes as change (change.field)}
        <li>
          <strong class:mono={fieldName(change.field) === change.field}>{fieldName(change.field)}</strong>
          <div class="values">
            {#if change.before === undefined}<span class="muted">no value</span>{:else}<del>{change.before}</del>{/if}
            <span aria-label="becomes">→</span>
            {#if change.after === undefined}<span class="muted">removed</span>{:else}<ins>{change.after}</ins>{/if}
          </div>
        </li>
      {/each}
    </ul>
  </div>
{:else if !notice}
  <p class="muted">Save to propose your edits. Nothing is written before you confirm it on the server.</p>
{/if}

<style>
  p:last-child { margin-bottom: 0; }
  .notice { padding: 8px 12px; border-radius: var(--radius); border: 1px solid var(--line-strong); color: var(--ink); }
  .notice.done { border-color: var(--healthy); color: var(--healthy-text); }
  .notice.problem { border-color: var(--failure); color: var(--failure-text); }
  .command { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-bottom: 16px; }
  code {
    flex: 1; min-width: 0; padding: 7px 10px; border-radius: var(--radius); background: var(--surface-sunken);
    overflow-wrap: anywhere; user-select: all;
  }
  ul { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 12px; }
  li strong { overflow-wrap: anywhere; }
  .values { display: flex; flex-wrap: wrap; gap: 4px 8px; align-items: baseline; }
  del, ins { text-decoration: none; white-space: pre-wrap; overflow-wrap: anywhere; max-height: 8em; overflow: auto; }
  del { color: var(--ink-muted); }
  ins { font-weight: 500; }
</style>
