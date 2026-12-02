<script lang="ts" module>
  export interface Column<T> {
    key: string;
    label: string;
    numeric?: boolean;
    /** Sort value; columns without one are not sortable. */
    sort?: (row: T) => number | string;
  }
</script>

<script lang="ts" generics="T">
  import { untrack, type Snippet } from "svelte";

  let { rows, columns, row, initialSort, rowClass, limit = 100, caption }: {
    rows: T[];
    columns: Column<T>[];
    /** Renders the cells of one row, in column order. */
    row: Snippet<[T]>;
    initialSort?: { key: string; descending: boolean };
    rowClass?: (row: T) => string;
    limit?: number;
    caption?: string;
  } = $props();

  // The initial sort only seeds the state; the user changes it afterwards.
  let sortKey = $state(untrack(() => initialSort?.key ?? ""));
  let descending = $state(untrack(() => initialSort?.descending ?? true));
  let showAll = $state(false);

  const sorted = $derived.by(() => {
    const column = columns.find((candidate) => candidate.key === sortKey);
    if (!column?.sort) return rows;
    const value = column.sort;
    return [...rows].sort((a, b) => {
      const x = value(a), y = value(b);
      const order = typeof x === "number" && typeof y === "number" ? x - y : String(x).localeCompare(String(y));
      return descending ? -order : order;
    });
  });
  const visible = $derived(showAll ? sorted : sorted.slice(0, limit));

  function toggle(column: Column<T>) {
    if (!column.sort) return;
    if (sortKey === column.key) descending = !descending;
    else {
      sortKey = column.key;
      descending = column.numeric ?? false;
    }
  }
</script>

<div class="wrap">
  <table>
    {#if caption}<caption class="visually-hidden">{caption}</caption>{/if}
    <thead>
      <tr>
        {#each columns as column (column.key)}
          <th class:num={column.numeric}
              aria-sort={sortKey === column.key ? (descending ? "descending" : "ascending") : undefined}>
            {#if column.sort}
              <button type="button" onclick={() => toggle(column)}>
                {column.label}<span class="arrow" aria-hidden="true">{sortKey === column.key ? (descending ? "↓" : "↑") : ""}</span>
              </button>
            {:else}
              {column.label}
            {/if}
          </th>
        {/each}
      </tr>
    </thead>
    <tbody>
      {#each visible as item, index (index)}
        <tr class={rowClass?.(item) ?? ""}>{@render row(item)}</tr>
      {/each}
    </tbody>
  </table>
</div>
{#if sorted.length > limit}
  <div class="more">
    <button class="button" type="button" onclick={() => (showAll = !showAll)}>
      {showAll ? `Show first ${limit}` : `Show all ${sorted.length} rows`}
    </button>
  </div>
{/if}

<style>
  .wrap { overflow-x: auto; }
  table { width: 100%; border-collapse: collapse; font-size: 13px; }
  th, :global(.wrap td) {
    padding: 8px 12px; text-align: left; border-bottom: 1px solid var(--grid); white-space: nowrap;
  }
  th { font-weight: 500; color: var(--ink-secondary); position: sticky; top: 0; background: var(--surface-raised); }
  th.num, :global(.wrap td.num) { text-align: right; font-variant-numeric: tabular-nums; }
  th button { all: unset; cursor: pointer; }
  th button:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
  .arrow { display: inline-block; width: 1em; color: var(--ink-muted); }
  tbody tr:hover { background: var(--surface-hover); }
  :global(.wrap tr.outlier) { background: var(--surface-selected); }
  .more { padding: 12px; display: flex; justify-content: center; }
  .visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
</style>
