<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import Badge from "#lib/components/ui/Badge.svelte";

	const { Story } = defineMeta({
		title: "Components/Badge",
		component: Badge,
		parameters: {
			docs: {
				description: {
					component: "A short status. Every variant but `neutral` has an icon. It is not interactive."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Camera from "@lucide/svelte/icons/camera";

	const variants = ["neutral", "info", "success", "warning", "serious", "critical"] as const;
</script>

<Story name="Variants" asChild>
	<div class="row">
		{#each variants as variant (variant)}
			<Badge {variant}>{variant}</Badge>
		{/each}
	</div>
</Story>

<Story name="Sizes" asChild>
	<div class="column">
		<div class="row">
			{#each variants as variant (variant)}
				<Badge {variant} size="default">{variant}</Badge>
			{/each}
		</div>
		<div class="row">
			{#each variants as variant (variant)}
				<Badge {variant} size="compact">{variant}</Badge>
			{/each}
		</div>
	</div>
</Story>

<Story name="Composition" asChild>
	<div class="column">
		<div class="row">
			<Badge>
				{#snippet icon()}<Camera size={12} />{/snippet}
				Neutral with an icon
			</Badge>
			<Badge variant="success">
				{#snippet icon()}<Camera size={12} />{/snippet}
				Replaced icon
			</Badge>
			<Badge variant="info">
				{#snippet child({ props })}
					<strong {...props}>Own element</strong>
				{/snippet}
			</Badge>
		</div>
		<div class="panel">
			{#each variants as variant (variant)}
				<Badge {variant}>On a panel</Badge>
			{/each}
		</div>
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="narrow">
		<Badge variant="warning">A long status that wraps onto several lines in a narrow column</Badge>
		<Badge variant="critical">an_unbroken_identifier_0123456789abcdef0123456789</Badge>
	</div>
</Story>

<style>
	.column {
		display: grid;
		justify-items: start;
		gap: 16px;
	}

	.row,
	.panel {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 8px;
	}

	.panel {
		border: 1px solid var(--line);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		padding: 16px;
	}

	.narrow {
		display: grid;
		width: 180px;
		justify-items: start;
		gap: 8px;
	}
</style>
