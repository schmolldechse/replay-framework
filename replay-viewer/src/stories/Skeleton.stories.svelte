<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { Skeleton } from "#lib/components/ui/skeleton/index.ts";

	const { Story } = defineMeta({
		title: "Components/Skeleton",
		component: Skeleton,
		parameters: {
			docs: {
				description: {
					component:
						"A placeholder in the shape of content that is on its way. It is hidden from assistive technology: the region around it says that it is loading."
				}
			}
		}
	});
</script>

<Story name="Variants" asChild>
	<div class="column">
		<Skeleton variant="text" />
		<Skeleton variant="block" />
		<Skeleton variant="circle" />
	</div>
</Story>

<Story name="Sizes" asChild>
	<div class="column">
		<Skeleton variant="text" width="45%" height={18} />
		<Skeleton width={200} height="2rem" />
		<Skeleton width="calc(100% - 4rem)" />
		<div class="row">
			<Skeleton variant="circle" width={28} />
			<Skeleton variant="circle" height="3rem" />
		</div>
	</div>
</Story>

<Story name="Composition" asChild>
	<div class="column" aria-busy="true">
		<p class="sr-only">Loading replays</p>
		{#each [70, 55, 80] as width (width)}
			<div class="row">
				<Skeleton variant="circle" width={28} />
				<div class="lines">
					<Skeleton variant="text" width="{width}%" />
					<Skeleton variant="text" width="{width / 2}%" />
				</div>
				<Skeleton width={64} height={20} />
			</div>
		{/each}
		<Skeleton />
		<Skeleton>
			{#snippet child({ props })}
				<div {...props}></div>
			{/snippet}
		</Skeleton>
	</div>
</Story>

<style>
	.column {
		display: grid;
		max-width: 360px;
		gap: 12px;
	}

	.row {
		display: flex;
		align-items: center;
		gap: 10px;
	}

	.lines {
		display: grid;
		flex: 1;
		gap: 6px;
	}
</style>
