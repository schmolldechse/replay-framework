<script lang="ts">
	// The page while a linked report is fetched and decrypted.
	import AppShell from "../shell/AppShell.svelte";
	import Skeleton from "../ui/skeleton/Skeleton.svelte";
</script>

<AppShell area="Diagnostics">
	<div data-component="report-loading">
		<p role="status">Fetching and decrypting the report</p>
		<Skeleton variant="block" height="4rem" />
		<Skeleton variant="block" height="5rem" />
		<Skeleton variant="block" height="16rem" />
	</div>
</AppShell>

<style>
	div {
		display: grid;
		gap: 24px;
	}

	p {
		margin: 0;
		color: var(--ink-muted);
	}
</style>
