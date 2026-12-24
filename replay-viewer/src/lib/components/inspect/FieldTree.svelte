<script lang="ts">
	import { untrack } from "svelte";
	import type { PacketField } from "#lib/generated/inspector.ts";
	import type { Copier } from "./copier.svelte.ts";
	import CopyValue from "./CopyValue.svelte";
	import Self from "./FieldTree.svelte";

	let {
		field,
		copier,
		depth = 0,
		expand = false
	}: { field: PacketField; copier: Copier; depth?: number; expand?: boolean } = $props();

	// What a branch holds is only rendered while it is open: packets can be wide.
	let open = $state(untrack(() => expand || depth < 2));
</script>

{#if field.children.length}
	<details bind:open>
		<summary>
			<span data-name>{field.name}</span>
			<span data-type>{field.type}</span>
			{#if field.value !== undefined}<CopyValue value={field.value} {copier} />{/if}
			<span data-type>({field.children.length})</span>
		</summary>
		{#if open}
			<div data-children>
				{#each field.children as child, index (index)}
					<Self field={child} {copier} depth={depth + 1} {expand} />
				{/each}
				{#if field.truncated}<p>Parts of this field were left out.</p>{/if}
			</div>
		{/if}
	</details>
{:else}
	<div data-leaf>
		<span data-name>{field.name}</span>
		<span data-type>{field.type}</span>
		{#if field.value !== undefined}<CopyValue value={field.value} {copier} />{:else}<span data-type>-</span>{/if}
		{#if field.truncated}<span data-type>cut</span>{/if}
	</div>
{/if}

<style>
	summary,
	[data-leaf] {
		padding: 2px 0;
		font: 0.8125rem/1.6 var(--font-mono);
		overflow-wrap: anywhere;
	}

	summary {
		cursor: pointer;
	}

	[data-leaf] {
		padding-left: 14px;
	}

	[data-children] {
		margin-left: 5px;
		border-left: 1px solid var(--line-strong);
		padding-left: 8px;
	}

	[data-name] {
		margin-right: 6px;
		font-weight: 600;
	}

	[data-type] {
		margin-right: 6px;
		color: var(--ink-muted);
	}

	p {
		margin: 2px 0 2px 14px;
		color: var(--ink-muted);
		font-size: 0.75rem;
	}
</style>
