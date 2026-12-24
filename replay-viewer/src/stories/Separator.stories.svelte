<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import Separator from "#lib/components/ui/Separator.svelte";

	const { Story } = defineMeta({
		title: "Components/Separator",
		component: Separator,
		parameters: {
			docs: {
				description: { component: "A 1px line between regions. Decorative unless `decorative={false}`." }
			}
		}
	});
</script>

<script lang="ts">
	let element = $state<HTMLDivElement | null>(null);
	let orientation = $state("");
</script>

<Story name="Orientation" asChild>
	<div class="column">
		<span>Above</span>
		<Separator />
		<span>Below</span>
		<div class="row">
			<span>Left</span>
			<Separator orientation="vertical" />
			<span>Middle</span>
			<Separator orientation="vertical" />
			<span>Right</span>
		</div>
		<div>
			In running text <Separator orientation="vertical" /> it is one line high.
		</div>
	</div>
</Story>

<Story name="Composition" asChild>
	<div class="column">
		<span>Announced to assistive technology</span>
		<Separator decorative={false} />
		<span>Own element</span>
		<Separator>
			{#snippet child({ props })}
				<hr {...props} />
			{/snippet}
		</Separator>
		<span>Referenced</span>
		<Separator bind:ref={element} />
		<button type="button" onclick={() => (orientation = element?.dataset.orientation ?? "")}>Read the element</button>
		<span aria-live="polite">{orientation}</span>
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
		gap: 12px;
	}
</style>
