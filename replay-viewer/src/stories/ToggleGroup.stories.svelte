<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { ToggleGroupItem, ToggleGroupRoot } from "#lib/components/ui/toggle-group/index.ts";

	const { Story } = defineMeta({
		title: "Components/Toggle Group",
		component: ToggleGroupRoot,
		parameters: {
			docs: {
				description: {
					component:
						"Related buttons of which one or several stay pressed. Tab reaches the group once; the arrow keys move along it, Home and End jump, Space and Enter press."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Binary from "@lucide/svelte/icons/binary";
	import ChartColumn from "@lucide/svelte/icons/chart-column";
	import List from "@lucide/svelte/icons/list";

	let measure = $state<string | undefined>("frames");
	let tracks = $state<string[]>(["global", "world"]);
	let changes = $state(0);
	let views = $state(["Overview", "Packets", "Timeline"]);
	let root = $state<HTMLDivElement | null>(null);
	let found = $state("");

	const trackNames = [
		["global", "Global", "var(--track-global)"],
		["world", "World", "var(--track-world)"],
		["state", "State", "var(--track-state)"],
		["block-state", "Block state", "var(--track-block-state)"]
	] as const;
</script>

<Story name="Types" asChild>
	<div class="column">
		<ToggleGroupRoot type="single" bind:value={measure} onValueChange={() => changes++} aria-label="Measure">
			<ToggleGroupItem value="frames">Frames</ToggleGroupItem>
			<ToggleGroupItem value="bytes">Payload bytes</ToggleGroupItem>
			<ToggleGroupItem value="duration">Duration</ToggleGroupItem>
		</ToggleGroupRoot>
		<p data-testid="single">Value: {measure ?? "none"}, changes: {changes}</p>

		<ToggleGroupRoot type="multiple" bind:value={tracks} aria-label="Tracks">
			{#each trackNames as [value, name, color] (value)}
				<ToggleGroupItem {value}><i style:background={color}></i>{name}</ToggleGroupItem>
			{/each}
		</ToggleGroupRoot>
		<p data-testid="multiple">Value: {tracks.join(", ") || "none"}</p>
		<button type="button" onclick={() => ((measure = "bytes"), (tracks = ["state"]))}>Set from outside</button>
	</div>
</Story>

<Story name="Selection required" asChild>
	<div class="column">
		<ToggleGroupRoot type="single" value="fields" selectionRequired aria-label="Contents">
			<ToggleGroupItem value="fields">Fields</ToggleGroupItem>
			<ToggleGroupItem value="bytes">Bytes</ToggleGroupItem>
		</ToggleGroupRoot>
		<ToggleGroupRoot type="multiple" value={["a"]} selectionRequired aria-label="At least one">
			<ToggleGroupItem value="a">At least</ToggleGroupItem>
			<ToggleGroupItem value="b">one stays</ToggleGroupItem>
		</ToggleGroupRoot>
	</div>
</Story>

<Story name="Sizes and icons" asChild>
	<div class="column">
		{#each ["default", "compact"] as const as size (size)}
			<div class="row">
				<ToggleGroupRoot type="single" value="list" {size} aria-label="View, {size}">
					<ToggleGroupItem value="list" iconOnly aria-label="List"><List /></ToggleGroupItem>
					<ToggleGroupItem value="chart" iconOnly aria-label="Chart"><ChartColumn /></ToggleGroupItem>
					<ToggleGroupItem value="bytes" iconOnly aria-label="Bytes"><Binary /></ToggleGroupItem>
				</ToggleGroupRoot>
				<ToggleGroupRoot type="single" value="fields" {size} aria-label="Contents, {size}">
					<ToggleGroupItem value="fields"><List />Fields</ToggleGroupItem>
					<ToggleGroupItem value="bytes">Bytes</ToggleGroupItem>
				</ToggleGroupRoot>
			</div>
		{/each}
	</div>
</Story>

<Story name="Orientation" asChild>
	<ToggleGroupRoot type="single" value="Overview" orientation="vertical" aria-label="Section">
		{#each ["Overview", "Packets", "Timeline"] as name (name)}
			<ToggleGroupItem value={name}>{name}</ToggleGroupItem>
		{/each}
	</ToggleGroupRoot>
</Story>

<Story name="Disabled" asChild>
	<div class="column">
		<ToggleGroupRoot type="single" value="one" aria-label="One item disabled">
			<ToggleGroupItem value="one">One</ToggleGroupItem>
			<ToggleGroupItem value="two" disabled>Two</ToggleGroupItem>
			<ToggleGroupItem value="three">Three</ToggleGroupItem>
		</ToggleGroupRoot>
		<ToggleGroupRoot type="single" value="one" disabled aria-label="Group disabled">
			<ToggleGroupItem value="one">One</ToggleGroupItem>
			<ToggleGroupItem value="two">Two</ToggleGroupItem>
		</ToggleGroupRoot>
	</div>
</Story>

<Story name="Keyboard" asChild>
	<div class="column">
		<span id="no-loop">Without looping</span>
		<ToggleGroupRoot type="multiple" loop={false} aria-labelledby="no-loop">
			<ToggleGroupItem value="a">First</ToggleGroupItem>
			<ToggleGroupItem value="b">Last</ToggleGroupItem>
		</ToggleGroupRoot>
		<span id="no-roving">Without roving focus: every item is a tab stop</span>
		<ToggleGroupRoot type="multiple" rovingFocus={false} aria-labelledby="no-roving">
			<ToggleGroupItem value="a">First</ToggleGroupItem>
			<ToggleGroupItem value="b">Second</ToggleGroupItem>
		</ToggleGroupRoot>
		<ToggleGroupRoot type="multiple" semanticRole="toolbar" aria-label="Toolbar">
			<ToggleGroupItem value="a">In a</ToggleGroupItem>
			<ToggleGroupItem value="b">toolbar</ToggleGroupItem>
		</ToggleGroupRoot>
	</div>
</Story>

<Story name="Changing items" asChild>
	<div class="column">
		<ToggleGroupRoot type="single" aria-label="Views">
			{#each views as view (view)}
				<ToggleGroupItem value={view}>{view}</ToggleGroupItem>
			{/each}
		</ToggleGroupRoot>
		<div class="row">
			<button type="button" onclick={() => (views = [...views].reverse())}>Reverse</button>
			<button type="button" onclick={() => (views = views.slice(1))}>Remove first</button>
		</div>
	</div>
</Story>

<Story name="Composition" asChild>
	<div class="column">
		<ToggleGroupRoot type="multiple" aria-label="State in the label" bind:ref={root}>
			<ToggleGroupItem value="follow">
				{#snippet children({ pressed })}Follow: {pressed ? "on" : "off"}{/snippet}
			</ToggleGroupItem>
		</ToggleGroupRoot>
		<button type="button" onclick={() => (found = root?.getAttribute("aria-label") ?? "")}>Read the ref</button>
		<p data-testid="ref">{found}</p>

		<ToggleGroupRoot type="single" aria-label="Own elements">
			{#snippet child({ props })}
				<section {...props}>
					<ToggleGroupItem value="a">
						{#snippet child({ pressed, props })}
							<button {...props} data-own>Own button{pressed ? " ✓" : ""}</button>
						{/snippet}
					</ToggleGroupItem>
					<ToggleGroupItem value="b">Plain item</ToggleGroupItem>
				</section>
			{/snippet}
		</ToggleGroupRoot>
	</div>
</Story>

<Story name="Narrow" asChild>
	<div class="narrow">
		<ToggleGroupRoot type="multiple" value={["world"]} aria-label="Tracks in a narrow column">
			{#each trackNames as [value, name] (value)}
				<ToggleGroupItem {value}>{name}</ToggleGroupItem>
			{/each}
		</ToggleGroupRoot>
	</div>
</Story>

<style>
	.column {
		display: grid;
		justify-items: start;
		gap: 12px;
	}

	.row {
		display: flex;
		flex-wrap: wrap;
		gap: 12px;
		align-items: center;
	}

	.narrow {
		width: 200px;
	}

	i {
		width: 8px;
		height: 8px;
		border-radius: var(--radius-mark);
	}
</style>
