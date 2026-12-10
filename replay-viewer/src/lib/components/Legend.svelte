<script lang="ts">
	let { items }: { items: { label: string; color: string; value?: string }[] } = $props();
</script>

<ul class="legend">
	{#each items as item (item.label)}
		<li>
			<i style:background={item.color}></i>{item.label}{#if item.value}<span class="muted">{item.value}</span>{/if}
		</li>
	{/each}
</ul>

<style>
	.legend {
		display: flex;
		flex-wrap: wrap;
		gap: 6px 16px;
		margin: 0 0 12px;
		padding: 0;
		list-style: none;
		font-size: 13px;
		color: var(--ink-secondary);
	}
	li {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}
	i {
		width: 10px;
		height: 10px;
		border-radius: 2px;
		flex: none;
	}
	span {
		margin-left: 2px;
		font-variant-numeric: tabular-nums;
	}
</style>
