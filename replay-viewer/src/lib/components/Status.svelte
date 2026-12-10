<script lang="ts" module>
  export type Tone = "healthy" | "warning" | "stall" | "failure";
</script>

<script lang="ts">
  // A status always shows its icon and a label, never color alone.
  let { tone, label }: { tone: Tone; label: string } = $props();
</script>

<span class="status {tone}">
  <svg viewBox="0 0 16 16" aria-hidden="true">
    {#if tone === "healthy"}
      <circle cx="8" cy="8" r="7" fill="var(--healthy)" />
      <path d="M4.8 8.2l2.1 2.1 4.3-4.6" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
    {:else if tone === "warning"}
      <path d="M8 1.5l7 12.5H1z" fill="var(--warning)" stroke="var(--warning)" stroke-linejoin="round" />
      <path d="M8 6v3.6" stroke="#0b0b0b" stroke-width="1.8" stroke-linecap="round" />
      <circle cx="8" cy="11.8" r="1" fill="#0b0b0b" />
    {:else if tone === "stall"}
      <circle cx="8" cy="8" r="7" fill="var(--stall)" />
      <path d="M6 5v6M10 5v6" stroke="#fff" stroke-width="1.8" stroke-linecap="round" />
    {:else}
      <circle cx="8" cy="8" r="7" fill="var(--failure)" />
      <path d="M5.5 5.5l5 5M10.5 5.5l-5 5" stroke="#fff" stroke-width="1.8" stroke-linecap="round" />
    {/if}
  </svg>
  {label}
</span>

<style>
  .status { display: inline-flex; align-items: center; gap: 6px; font-weight: 500; white-space: nowrap; }
  svg { width: 16px; height: 16px; flex: none; }
</style>
