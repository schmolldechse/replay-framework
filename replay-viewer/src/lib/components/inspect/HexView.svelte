<script lang="ts">
	import { fromBase64 } from "../../bytes";
	import { bytes as size } from "../../format";
	import { hexDump } from "../../inspect/fields";

	let { payload, truncated, total }: { payload: string; truncated: boolean; total: number } = $props();

	const LINES = 256;
	let all = $state(false);
	const data = $derived(fromBase64(payload));
	const text = $derived(hexDump(data, all ? Infinity : LINES));
</script>

{#if truncated}
	<p class="muted">The server sends the first {size(data.length)} of {size(total)}.</p>
{/if}
{#if data.length}
	<pre>{text}</pre>
	{#if data.length > LINES * 16}
		<button class="button" type="button" onclick={() => (all = !all)}>
			{all ? "Show less" : `Show all ${size(data.length)}`}
		</button>
	{/if}
{:else}
	<p class="muted">The packet carries no bytes.</p>
{/if}

<style>
	pre {
		margin: 0 0 8px;
		padding: 10px;
		overflow: auto;
		font: 12px/1.6 var(--font-mono);
		background: var(--surface-sunken);
		border-radius: var(--radius-control);
	}
</style>
