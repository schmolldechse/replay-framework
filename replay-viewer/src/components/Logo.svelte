<script lang="ts">
  // The mark: an R whose stem breaks for a rewind chevron.
  let { size = 28, label = "Replay Framework" }: { size?: number; label?: string } = $props();
</script>

<svg viewBox="0 0 100 128" height={size} width={(size * 100) / 128} role="img" aria-label={label}>
  <g fill="none" stroke-width="12" stroke-linecap="round" stroke-linejoin="round">
    <path stroke="var(--ink)" d="M14 10V38M14 90V118M32 10H54C74 10 88 22 88 38C88 54 74 66 54 66H48M58 82L88 118" />
    <path stroke="var(--mark-accent)" d="M40 40L14 64L40 88" />
  </g>
</svg>
