<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { CheckboxRoot } from "#lib/components/ui/checkbox/index.ts";

	const { Story } = defineMeta({
		title: "Components/Checkbox",
		component: CheckboxRoot,
		parameters: {
			docs: {
				description: {
					component:
						"A box that is checked, unchecked or mixed. Name it with a `Label` and `for`; `CheckboxGroup` collects several values."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";
	import Label from "#lib/components/ui/Label.svelte";
	import { CheckboxGroup, CheckboxGroupLabel } from "#lib/components/ui/checkbox/index.ts";

	const tracks = ["global", "world", "state"];

	let checked = $state(false);
	let mixed = $state(true);
	let chosen = $state<string[]>(["global"]);
	let log = $state<string[]>([]);
	let submitted = $state("nothing yet");

	function note(entry: string) {
		log = [entry, ...log].slice(0, 4);
	}

	function submit(event: SubmitEvent & { currentTarget: HTMLFormElement }) {
		event.preventDefault();
		const data = new FormData(event.currentTarget);
		submitted = JSON.stringify([...data.entries()]);
	}
</script>

<Story name="States" asChild>
	<div class="grid">
		<div class="row">
			<CheckboxRoot id="states-off" />
			<Label for="states-off">Unchecked</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="states-on" checked />
			<Label for="states-on">Checked</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="states-mixed" indeterminate />
			<Label for="states-mixed">Indeterminate</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="states-invalid" aria-invalid="true" />
			<Label for="states-invalid">Invalid</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="states-readonly" checked readonly />
			<Label for="states-readonly">Read-only</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="states-disabled-off" disabled />
			<Label for="states-disabled-off">Disabled</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="states-disabled-on" checked disabled />
			<Label for="states-disabled-on">Disabled and checked</Label>
		</div>
	</div>
</Story>

<Story name="Controlled" asChild>
	<div class="column">
		<div class="row">
			<CheckboxRoot id="controlled-checked" bind:checked />
			<Label for="controlled-checked">checked: {checked}</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="controlled-mixed" bind:indeterminate={mixed} />
			<Label for="controlled-mixed">indeterminate: {mixed}</Label>
		</div>
		<div class="row">
			<Button onclick={() => (checked = !checked)}>Toggle from outside</Button>
			<Button onclick={() => (mixed = true)}>Make mixed</Button>
		</div>
	</div>
</Story>

<Story name="Callbacks" asChild>
	<div class="column">
		<div class="row">
			<CheckboxRoot
				id="callbacks"
				indeterminate
				onCheckedChange={(next) => note(`checked ${next}`)}
				onIndeterminateChange={(next) => note(`indeterminate ${next}`)}
			/>
			<Label for="callbacks">Press to see the calls</Label>
		</div>
		<p aria-live="polite">{log.join(", ") || "none"}</p>
	</div>
</Story>

<Story name="Group" asChild>
	<div class="column">
		<CheckboxGroup bind:value={chosen}>
			<CheckboxGroupLabel>Recorded tracks</CheckboxGroupLabel>
			{#each tracks as track (track)}
				<div class="row">
					<CheckboxRoot id="group-{track}" value={track} />
					<Label for="group-{track}">{track}</Label>
				</div>
			{/each}
			<div class="row">
				<CheckboxRoot id="group-blocks" value="blocks" disabled />
				<Label for="group-blocks">blocks (disabled)</Label>
			</div>
		</CheckboxGroup>
		<p aria-live="polite">value: {JSON.stringify(chosen)}</p>
		<div class="row">
			<CheckboxRoot
				id="group-all"
				checked={chosen.length === tracks.length}
				indeterminate={chosen.length > 0 && chosen.length < tracks.length}
				onclick={(event) => {
					event.preventDefault();
					chosen = chosen.length === tracks.length ? [] : [...tracks];
				}}
			/>
			<Label for="group-all">All tracks</Label>
		</div>
		<CheckboxGroup disabled value={["a"]} aria-label="Disabled group">
			<div class="row">
				<CheckboxRoot id="group-off" value="a" />
				<Label for="group-off">Disabled group</Label>
			</div>
		</CheckboxGroup>
		<CheckboxGroup readonly value={["a"]} aria-label="Read-only group">
			<div class="row">
				<CheckboxRoot id="group-readonly" value="a" />
				<Label for="group-readonly">Read-only group</Label>
			</div>
		</CheckboxGroup>
	</div>
</Story>

<Story name="Forms" asChild>
	<form class="column" onsubmit={submit}>
		<div class="row">
			<CheckboxRoot id="form-terms" name="terms" required />
			<Label for="form-terms">Required</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="form-log" name="log" value="server" checked />
			<Label for="form-log">With its own value</Label>
		</div>
		<CheckboxGroup name="track" required>
			<CheckboxGroupLabel>At least one track</CheckboxGroupLabel>
			{#each tracks as track (track)}
				<div class="row">
					<CheckboxRoot id="form-{track}" value={track} />
					<Label for="form-{track}">{track}</Label>
				</div>
			{/each}
		</CheckboxGroup>
		<div class="row"><Button type="submit" variant="primary">Submit</Button></div>
		<p aria-live="polite">Submitted: {submitted}</p>
	</form>
</Story>

<Story name="Composition" asChild>
	<div class="column">
		<div class="row">
			<Label><CheckboxRoot /> Wrapped by its label</Label>
		</div>
		<div class="row">
			<CheckboxRoot aria-label="Own mark">
				{#snippet children({ checked })}{checked ? "×" : ""}{/snippet}
			</CheckboxRoot>
			<span>Own mark</span>
		</div>
		<div class="row">
			<CheckboxRoot aria-label="Own element">
				{#snippet child({ props, checked })}
					<button {...props}>{checked ? "1" : "0"}</button>
				{/snippet}
			</CheckboxRoot>
			<span>Own element</span>
		</div>
	</div>
</Story>

<Story name="Keyboard" asChild>
	<div class="column">
		<div class="row">
			<CheckboxRoot id="keyboard-first" />
			<Label for="keyboard-first">First</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="keyboard-skipped" disabled />
			<Label for="keyboard-skipped">Skipped</Label>
		</div>
		<div class="row">
			<CheckboxRoot id="keyboard-readonly" readonly />
			<Label for="keyboard-readonly">Read-only is reached</Label>
		</div>
		<ul>
			<li><kbd>Tab</kbd> moves on; a disabled box is skipped.</li>
			<li><kbd>Space</kbd> toggles. <kbd>Enter</kbd> does nothing.</li>
		</ul>
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="narrow">
		<div class="row">
			<CheckboxRoot id="long" />
			<Label for="long">A long label that wraps onto several lines, with an_unbroken_identifier_0123456789.</Label>
		</div>
	</div>
</Story>

<style>
	.column {
		display: grid;
		justify-items: start;
		gap: 16px;
	}

	.grid {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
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
