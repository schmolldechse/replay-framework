<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import Identity from "#lib/components/brand/Identity.svelte";

	const { Story } = defineMeta({
		title: "Brand/Identity",
		component: Identity,
		parameters: {
			docs: {
				description: {
					component:
						"The logo, the wordmark and the area of the viewer, as a link to the start. On narrow screens the area moves under the wordmark. The chevron rewinds a little under the pointer and on keyboard focus."
				}
			}
		}
	});

	const areas = ["Diagnostics", "Metadata Editor", "Inspection"];
</script>

<Story name="Variants" asChild>
	<div class="grid justify-items-start gap-8">
		<p>Path: one line</p>
		{#each areas as area (area)}
			<Identity {area} layout="path" />
		{/each}
		<p>Stack: two lines</p>
		{#each areas as area (area)}
			<Identity {area} layout="stack" />
		{/each}
		<p>Automatic: a path, and a stack below 640 px</p>
		<Identity area="Metadata Editor" />
		<p>Without an area</p>
		<Identity />
	</div>
</Story>

<Story name="Sizes" asChild>
	<div class="grid justify-items-start gap-8">
		<Identity area="Diagnostics" />
		<Identity size="large" />
		<Identity size="large" area="Diagnostics" />
		<Identity size="large" area="Diagnostics" layout="stack" />
	</div>
</Story>

<Story name="Composition" asChild>
	<header class="border-line bg-surface-raised flex h-14 items-center gap-7 border-b px-4">
		<Identity area="Inspection" />
		<span class="text-ink-muted ml-auto font-mono text-xs">world track</span>
	</header>
</Story>

<Story name="Keyboard" asChild>
	<div class="grid justify-items-start gap-4">
		<p>It is a link: Tab focuses it and Enter follows it.</p>
		<Identity area="Diagnostics" />
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="grid w-56 justify-items-start gap-6">
		<Identity area="An area with a name that does not fit" layout="path" />
		<Identity area="An area with a name that does not fit" layout="stack" />
	</div>
</Story>
