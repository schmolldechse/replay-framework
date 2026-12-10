<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { InputRoot } from "#lib/components/ui/input/index.ts";

	const { Story } = defineMeta({
		title: "Components/Input",
		component: InputRoot,
		parameters: {
			docs: {
				description: {
					component:
						"A form field whose `Label` sits in the top line of its frame. Link them with `for` and `id`; `InputRoot` connects control, description and error."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";
	import Label from "#lib/components/ui/Label.svelte";
	import {
		InputControl,
		InputDescription,
		InputError,
		InputTextarea,
		type InputValue
	} from "#lib/components/ui/input/index.ts";

	const types = ["text", "search", "email", "url", "tel", "password", "number", "date", "time", "datetime-local"] as const;

	let text = $state<InputValue>("Value");
	let amount = $state<InputValue>(12);
	let notes = $state("First line");
	let changes = $state<string[]>([]);
	let files = $state<string[]>([]);
	let element = $state<HTMLInputElement | null>(null);

	function log(entry: string) {
		changes = [entry, ...changes].slice(0, 4);
	}
</script>

<Story name="Value kinds" asChild>
	<div class="column">
		<InputRoot>
			<Label for="value-kinds-1">Text</Label>
			<InputControl id="value-kinds-1" value="Supporting text" />
		</InputRoot>
		<InputRoot>
			<Label for="value-kinds-2">Record</Label>
			<InputControl id="value-kinds-2" data-value-kind="record" value="0123456789abcdef-0123-4567" />
		</InputRoot>
	</div>
</Story>

<Story name="Types" asChild>
	<div class="grid">
		{#each types as type (type)}
			<InputRoot>
				<Label for="types-{type}">{type}</Label>
				<InputControl id="types-{type}" {type} />
			</InputRoot>
		{/each}
		<InputRoot>
			<Label for="types-2">file</Label>
			<InputControl id="types-2" type="file" dropLabel="or drop a report here" />
		</InputRoot>
		<InputRoot>
			<Label for="types-3">file, multiple</Label>
			<InputControl id="types-3" type="file" multiple />
		</InputRoot>
	</div>
</Story>

<Story name="States" asChild>
	<div class="grid">
		<InputRoot>
			<Label for="states-1">Default</Label>
			<InputControl id="states-1" placeholder="Placeholder" />
		</InputRoot>
		<InputRoot>
			<Label for="states-2">Filled</Label>
			<InputControl id="states-2" value="Value" />
		</InputRoot>
		<InputRoot invalid>
			<Label for="states-3">Invalid</Label>
			<InputControl id="states-3" value="Value" />
			<InputError>Say what is wrong and what to enter.</InputError>
		</InputRoot>
		<InputRoot disabled>
			<Label for="states-4">Disabled</Label>
			<InputControl id="states-4" value="Value" />
		</InputRoot>
		<InputRoot readonly>
			<Label for="states-5">Read-only</Label>
			<InputControl id="states-5" value="Value" />
		</InputRoot>
		<InputRoot required>
			<Label for="states-6">Required</Label>
			<InputControl id="states-6" />
		</InputRoot>
		<InputRoot disabled>
			<Label for="states-7">Disabled file</Label>
			<InputControl id="states-7" type="file" />
		</InputRoot>
		<InputRoot invalid>
			<Label for="states-8">Invalid textarea</Label>
			<InputTextarea id="states-8" />
			<InputError>This field is required.</InputError>
		</InputRoot>
	</div>
</Story>

<Story name="Controlled" asChild>
	<div class="column">
		<InputRoot>
			<Label for="controlled-1">Text</Label>
			<InputControl id="controlled-1" bind:value={text} />
		</InputRoot>
		<InputRoot>
			<Label for="controlled-2">Number</Label>
			<InputControl id="controlled-2" type="number" bind:value={amount} />
		</InputRoot>
		<InputRoot>
			<Label for="controlled-3">Textarea</Label>
			<InputTextarea id="controlled-3" bind:value={notes} />
		</InputRoot>
		<p aria-live="polite">{JSON.stringify({ text, amount, notes })}</p>
		<div class="row">
			<Button
				onclick={() => {
					text = "Set by the page";
					amount = 42;
					notes = "";
				}}
			>
				Set from outside
			</Button>
		</div>
	</div>
</Story>

<Story name="Callbacks" asChild>
	<div class="column">
		<InputRoot>
			<Label for="callbacks-1">onValueChange</Label>
			<InputControl id="callbacks-1" onValueChange={(value) => log(`value ${value}`)} />
		</InputRoot>
		<InputRoot>
			<Label for="callbacks-2">onFilesChange</Label>
			<InputControl
				id="callbacks-2"
				type="file"
				multiple
				onFilesChange={(chosen) => (files = chosen.map((file) => file.name))}
			/>
		</InputRoot>
		<p aria-live="polite">Changes: {changes.join(", ") || "none"}</p>
		<p aria-live="polite">Files: {files.join(", ") || "none"}</p>
	</div>
</Story>

<Story name="Composition" asChild>
	<div class="column">
		<InputRoot hasDescription invalid>
			<Label for="composition-1">Every part</Label>
			<InputControl id="composition-1" value="Value" />
			<InputDescription>Supporting text that stays visible.</InputDescription>
			<InputError>Error text that appears while invalid.</InputError>
		</InputRoot>

		<div class="row">
			<div class="grow">
				<InputRoot>
					<Label for="composition-2">Next to a button</Label>
					<InputControl id="composition-2" />
				</InputRoot>
			</div>
			<Button variant="primary">Apply</Button>
		</div>

		<InputControl aria-label="Control on its own" placeholder="Control on its own" />
		<InputTextarea aria-label="Textarea on its own" />

		<InputRoot>
			<Label for="composition-3">Own element</Label>
			<InputControl id="composition-3" bind:value={text}>
				{#snippet child({ props })}
					<input {...props} list="story-options" />
				{/snippet}
			</InputControl>
		</InputRoot>
		<datalist id="story-options">
			<option value="Option one"></option>
			<option value="Option two"></option>
		</datalist>

		<InputRoot>
			<Label for="composition-4">Referenced</Label>
			<InputControl id="composition-4" bind:ref={element} />
		</InputRoot>
		<div class="row"><Button variant="text" onclick={() => element?.focus()}>Focus the referenced control</Button></div>
	</div>
</Story>

<Story name="Keyboard" asChild>
	<div class="column">
		<InputRoot>
			<Label for="keyboard-1">First</Label>
			<InputControl id="keyboard-1" />
		</InputRoot>
		<InputRoot disabled>
			<Label for="keyboard-2">Skipped</Label>
			<InputControl id="keyboard-2" />
		</InputRoot>
		<InputRoot readonly>
			<Label for="keyboard-3">Read-only is reached</Label>
			<InputControl id="keyboard-3" value="Value" />
		</InputRoot>
		<ul>
			<li><kbd>Tab</kbd> moves to the next control; a disabled one is skipped.</li>
			<li>A click on the label focuses its control.</li>
		</ul>
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="narrow">
		<InputRoot hasDescription invalid>
			<Label for="long-content-1">A very long label that does not fit into the top line of the frame</Label>
			<InputControl
				id="long-content-1"
				data-value-kind="record"
				value="a_very_long_unbroken_value_0123456789abcdef0123456789"
			/>
			<InputDescription>A longer supporting text that wraps onto several lines in a narrow container.</InputDescription>
			<InputError>A longer error message that wraps as well, with an_unbroken_identifier_0123456789.</InputError>
		</InputRoot>
	</div>
</Story>

<style>
	.column {
		display: grid;
		max-width: 360px;
		gap: 16px;
	}

	.grid {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
		align-items: start;
		gap: 16px;
	}

	.row {
		display: flex;
		align-items: flex-end;
		gap: 12px;
	}

	.grow {
		flex: 1;
	}

	.narrow {
		width: 220px;
		overflow-wrap: anywhere;
	}
</style>
