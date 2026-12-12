<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import Button from "#lib/components/ui/Button.svelte";

	const { Story } = defineMeta({
		title: "Components/Button",
		component: Button,
		parameters: {
			docs: {
				description: {
					component:
						"Starts an action, or follows a link when it has an `href`. Drawn as a key that drops onto its lower edge while pressed."
				}
			}
		}
	});
</script>

<script lang="ts">
	import ArrowRight from "@lucide/svelte/icons/arrow-right";
	import Download from "@lucide/svelte/icons/download";
	import X from "@lucide/svelte/icons/x";

	const variants = ["primary", "secondary", "critical", "text"] as const;

	let presses = $state(0);
	let submits = $state(0);
	let loading = $state(false);
	let element = $state<HTMLButtonElement | HTMLAnchorElement | null>(null);
</script>

<Story name="Variants" asChild>
	<div class="row">
		<Button variant="primary">Primary</Button>
		<Button>Secondary</Button>
		<Button variant="critical">Critical</Button>
		<Button variant="text">Text</Button>
	</div>
</Story>

<Story name="Sizes" asChild>
	<div class="row">
		<Button size="small">Small</Button>
		<Button>Default</Button>
		<Button size="large">Large</Button>
		<Button size="icon" aria-label="Close"><X aria-hidden="true" /></Button>
	</div>
</Story>

<Story name="States" asChild>
	<div class="stack">
		{#each variants as variant (variant)}
			<div class="row">
				<Button {variant}>Default</Button>
				<Button {variant} disabled>Disabled</Button>
				<Button {variant} loading>Label</Button>
				<Button {variant} loading loadingLabel="Saving">Label</Button>
				<Button {variant} loading size="icon" aria-label="Close"><X aria-hidden="true" /></Button>
			</div>
		{/each}
	</div>
</Story>

<Story name="Callbacks" asChild>
	<div class="stack">
		<div class="row">
			<Button onclick={() => presses++}>Count a press</Button>
			<Button {loading} onclick={() => presses++}>Count unless loading</Button>
			<Button variant="text" onclick={() => (loading = !loading)}>Toggle loading</Button>
		</div>
		<p aria-live="polite">Pressed {presses} times.</p>

		<form
			class="row"
			onsubmit={(event) => {
				event.preventDefault();
				submits++;
			}}
		>
			<Button type="submit" variant="primary" {loading}>Submit</Button>
			<Button type="reset">Reset</Button>
			<Button>Does not submit</Button>
		</form>
		<p aria-live="polite">Submitted {submits} times.</p>
	</div>
</Story>

<Story name="Links" asChild>
	<div class="row">
		<Button href="#target">Link</Button>
		<Button href="#target" variant="primary">Primary link <ArrowRight aria-hidden="true" /></Button>
		<Button href="#target" disabled>Disabled link</Button>
		<Button href="#target" loading>Loading link</Button>
	</div>
</Story>

<Story name="Composition" asChild>
	<div class="stack">
		<div class="row">
			<Button variant="primary"><Download aria-hidden="true" /> Leading icon</Button>
			<Button>Trailing icon <ArrowRight aria-hidden="true" /></Button>
		</div>

		<div class="row">
			<Button variant="primary">
				{#snippet child({ props })}
					<summary {...props}>Own element</summary>
				{/snippet}
			</Button>
			<Button loading>
				{#snippet child({ props, loadingLabel })}
					<div {...props} role="button" tabindex="0">{loadingLabel}</div>
				{/snippet}
			</Button>
		</div>

		<div class="row">
			<Button bind:ref={element}>Referenced</Button>
			<Button variant="text" onclick={() => element?.focus()}>Focus the referenced button</Button>
		</div>
	</div>
</Story>

<Story name="Keyboard" asChild>
	<div class="stack">
		<div class="row">
			<Button onclick={() => presses++}>First</Button>
			<Button disabled>Skipped</Button>
			<Button loading>Focusable while loading</Button>
			<Button onclick={() => presses++}>Last</Button>
		</div>
		<ul>
			<li><kbd>Tab</kbd> moves to the next button; a disabled one is skipped.</li>
			<li><kbd>Enter</kbd> and <kbd>Space</kbd> press the button.</li>
			<li><kbd>Enter</kbd> follows a link.</li>
		</ul>
		<p aria-live="polite">Pressed {presses} times.</p>
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="narrow">
		<Button variant="primary">A very long label that has to wrap onto a second line in a narrow container</Button>
		<Button size="small">A_very_long_unbroken_identifier_0123456789abcdef0123456789</Button>
	</div>
</Story>

<style>
	.row {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 12px;
	}

	.stack {
		display: grid;
		gap: 16px;
	}

	.narrow {
		display: grid;
		width: 220px;
		gap: 12px;
		overflow-wrap: anywhere;
	}
</style>
