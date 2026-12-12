<script lang="ts">
	// How what is open is doing, such as "Connected" or "2 warnings".
	import Badge from "../ui/Badge.svelte";
	import type { ShellStatusProps } from "./types.ts";

	let { variant, label, icon: Icon }: ShellStatusProps = $props();
</script>

{#snippet own()}
	{#if Icon}<Icon size={12} strokeWidth={2.5} />{/if}
{/snippet}

<Badge {variant} icon={Icon ? own : undefined} role="status" data-shell-status>
	<span data-shell-status-label>{label}</span>
</Badge>
