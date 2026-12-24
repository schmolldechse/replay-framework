<script lang="ts">
	import { fromBase64 } from "#lib/bytes.ts";
	import Button from "#lib/components/ui/Button.svelte";
	import { bytes as size } from "#lib/format.ts";
	import { hexDump } from "#lib/inspect/fields.ts";

	let { payload, truncated, total }: { payload: string; truncated: boolean; total: number } = $props();

	const LINES = 256;
	let all = $state(false);
	const data = $derived(fromBase64(payload));
	const text = $derived(hexDump(data, all ? Infinity : LINES));
</script>

{#if truncated}
	<p>The server sends the first {size(data.length)} of {size(total)}.</p>
{/if}
{#if data.length}
	<!-- svelte-ignore a11y_no_noninteractive_tabindex (so that the arrow keys can scroll it) -->
	<pre tabindex="0" aria-label="Bytes of the packet">{text}</pre>
	{#if data.length > LINES * 16}
		<Button size="small" onclick={() => (all = !all)}>{all ? "Show less" : `Show all ${size(data.length)}`}</Button>
	{/if}
{:else}
	<p>The packet carries no bytes.</p>
{/if}

<style>
	p {
		margin: 0 0 8px;
		color: var(--ink-muted);
	}

	pre {
		max-height: 24rem;
		margin: 0 0 8px;
		overflow: auto;
		border-radius: var(--radius-control);
		background: var(--surface-sunken);
		padding: 10px;
		font: 0.75rem/1.6 var(--font-mono);
	}
</style>
