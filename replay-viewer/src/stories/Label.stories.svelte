<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import Label from "#lib/components/ui/Label.svelte";

	const { Story } = defineMeta({
		title: "Components/Label",
		component: Label,
		parameters: {
			docs: { description: { component: "The name of a control. A click on it reaches the control named by `for`." } }
		}
	});
</script>

<script lang="ts">
	let element = $state<HTMLLabelElement | null>(null);
	let presses = $state(0);
	let tag = $state("");
</script>

<Story name="Usage" asChild>
	<div class="row">
		<input id="label-terms" type="checkbox" />
		<Label for="label-terms">Accept the terms and conditions</Label>
	</div>
</Story>

<Story name="Composition" asChild>
	<div class="column">
		<div class="row">
			<Label>Wrapping its control <input type="checkbox" /></Label>
		</div>
		<div class="row">
			<input id="label-own" type="checkbox" />
			<Label for="label-own">
				{#snippet child({ props })}
					<label {...props}><em>Own element</em></label>
				{/snippet}
			</Label>
		</div>
		<div class="row">
			<Label bind:ref={element}>Referenced</Label>
			<button type="button" onclick={() => (tag = element?.tagName ?? "")}>Read the element</button>
			<span aria-live="polite">{tag}</span>
		</div>
	</div>
</Story>

<Story name="Callbacks" asChild>
	<div class="column">
		<Label onmousedown={() => presses++}>Double click me: the words are not selected</Label>
		<p aria-live="polite">onmousedown: {presses}</p>
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="narrow">
		<Label>A long label that wraps onto several lines, with an_unbroken_identifier_0123456789abcdef.</Label>
	</div>
</Story>

<style>
	.column {
		display: grid;
		gap: 16px;
	}

	.row {
		display: flex;
		align-items: center;
		gap: 8px;
	}

	.narrow {
		width: 220px;
		overflow-wrap: anywhere;
	}
</style>
