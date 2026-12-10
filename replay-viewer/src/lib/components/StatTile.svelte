<script lang="ts">
	let {
		label,
		value,
		unit = "",
		note = "",
		tone = "neutral"
	}: {
		label: string;
		value: string;
		unit?: string;
		note?: string;
		tone?: "neutral" | "good" | "bad";
	} = $props();
</script>

<div class="tile">
	<div class="label">{label}</div>
	<div class="value">
		{value}{#if unit}<small>{unit}</small>{/if}
	</div>
	{#if note}<div class="note {tone}">{note}</div>{/if}
</div>

<style>
	.tile {
		background: var(--surface-raised);
		border: 1px solid var(--line);
		border-radius: var(--radius-panel);
		box-shadow: var(--panel-shadow);
		padding: 16px 18px;
		min-width: 0;
	}
	.label {
		font-size: 13px;
		color: var(--ink-secondary);
	}
	.value {
		font-size: 28px;
		font-weight: 600;
		line-height: 1.2;
		margin: 4px 0 2px;
		overflow-wrap: anywhere;
	}
	.value small {
		font-size: 15px;
		font-weight: 400;
		color: var(--ink-secondary);
		margin-left: 3px;
	}
	.note {
		font-size: 13px;
		color: var(--ink-secondary);
	}
	.note.good {
		color: var(--healthy-text);
	}
	.note.bad {
		color: var(--failure-text);
	}
</style>
