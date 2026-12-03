<!-- One custom value of the replay, with the input its kind asks for. -->
<script lang="ts">
  import { display, lines } from "../../lib/edit/display";
  import { addValue, type Form, removeValue, reset, type Row, setValue } from "../../lib/edit/form";
  import FieldShell from "./FieldShell.svelte";

  let { row, moved, disabled, onedit }: {
    row: Row;
    moved: boolean;
    disabled: boolean;
    onedit: (change: (form: Form) => Form) => void;
  } = $props();

  const id = $derived(`field-${row.key}`);
  const invalid = $derived(row.problem !== undefined);
  const describedBy = $derived(invalid ? `${id}-problem` : undefined);
  const choices = $derived(row.input === "BOOLEAN" ? ["true", "false"] : row.options);

  const type = (value: string) => onedit((form) => setValue(form, row.key, value));
</script>

<FieldShell {id} label={row.key} mono changed={row.changed} {moved} problem={row.problem} {disabled}
            onreset={() => onedit((form) => reset(form, row.key))}>
  {#snippet actions()}
    {#if row.text !== undefined}
      <button type="button" {disabled} aria-label={`Remove value of ${row.key}`}
              onclick={() => onedit((form) => removeValue(form, row.key))}>Remove value</button>
    {:else}
      <button type="button" {disabled} aria-label={`Add value for ${row.key}`}
              onclick={() => onedit((form) => addValue(form, row.key))}>{row.removed ? "Keep value" : "Add value"}</button>
    {/if}
  {/snippet}

  {#if row.text === undefined}
    <p class="muted" {id}>{row.removed ? "The value will be removed." : "No value."}</p>
  {:else if row.input === "BOOLEAN" || row.input === "ENUM"}
    <select {id} {disabled} value={row.text} aria-invalid={invalid} aria-describedby={describedBy}
            onchange={(event) => type(event.currentTarget.value)}>
      {#each choices as choice (choice)}
        <option value={choice}>{display(choice)}</option>
      {/each}
    </select>
  {:else if row.input === "NUMBER"}
    <input {id} class="mono" type="text" inputmode="decimal" autocomplete="off" spellcheck="false" readonly={disabled}
           value={row.text} aria-invalid={invalid} aria-describedby={describedBy}
           oninput={(event) => type(event.currentTarget.value)} />
  {:else}
    <textarea {id} class:mono={row.input === "JSON"} rows={lines(row.text)} readonly={disabled} spellcheck={row.input === "STRING"}
              value={row.text} aria-invalid={invalid} aria-describedby={describedBy}
              oninput={(event) => type(event.currentTarget.value)}></textarea>
  {/if}
</FieldShell>

<style>
  p { margin: 0; }
</style>
