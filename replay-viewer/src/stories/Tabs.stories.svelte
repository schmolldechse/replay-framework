<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { TabsList, TabsPanel, TabsRoot, TabsTrigger } from "#lib/components/ui/tabs/index.ts";

	const { Story } = defineMeta({
		title: "Components/Tabs",
		component: TabsRoot,
		parameters: {
			docs: {
				description: {
					component:
						"Tabs switch between panels. Tab reaches the list once; the arrow keys move along it, Home and End jump. A choice that only changes what one panel shows is a Toggle Group."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Binary from "@lucide/svelte/icons/binary";
	import ChartColumn from "@lucide/svelte/icons/chart-column";
	import List from "@lucide/svelte/icons/list";

	let value = $state<string>();
	let changes = $state(0);
	let names = $state(["Overview", "Packets", "Timeline"]);

	const views = [
		["fields", "Fields", List],
		["bytes", "Bytes", Binary],
		["chart", "Chart", ChartColumn]
	] as const;
	const many = ["Overview", "Packet types", "Timeline", "Diagnostics"];
</script>

<Story name="Basic" asChild>
	<div class="column">
		<TabsRoot bind:value onValueChange={() => changes++}>
			<TabsList aria-label="Packet">
				<TabsTrigger value="fields">Fields</TabsTrigger>
				<TabsTrigger value="bytes">Bytes</TabsTrigger>
				<TabsTrigger value="occurrences">Occurrences <span class="count">214</span></TabsTrigger>
				<TabsTrigger value="errors" disabled>Errors</TabsTrigger>
			</TabsList>
			<TabsPanel value="fields">The decoded fields.</TabsPanel>
			<TabsPanel value="bytes">The raw bytes.</TabsPanel>
			<TabsPanel value="occurrences">Every frame with this packet.</TabsPanel>
			<TabsPanel value="errors">Decoding errors.</TabsPanel>
		</TabsRoot>
		<p data-testid="value">Value: {value ?? "none"}, changes: {changes}</p>
		<button type="button" onclick={() => (value = "bytes")}>Set from outside</button>
	</div>
</Story>

<Story name="Icons" asChild>
	<div class="column">
		<TabsRoot>
			<TabsList aria-label="Icons with text">
				{#each views as [id, name, Icon] (id)}
					<TabsTrigger value={id}><Icon />{name}</TabsTrigger>
				{/each}
			</TabsList>
			{#each views as [id, name] (id)}
				<TabsPanel value={id}>{name}</TabsPanel>
			{/each}
		</TabsRoot>
		<TabsRoot>
			<TabsList aria-label="Icons alone">
				{#each views as [id, name, Icon] (id)}
					<TabsTrigger value={id} iconOnly aria-label={name}><Icon /></TabsTrigger>
				{/each}
			</TabsList>
			{#each views as [id, name] (id)}
				<TabsPanel value={id}>{name}</TabsPanel>
			{/each}
		</TabsRoot>
	</div>
</Story>

<Story name="Orientation" asChild>
	<TabsRoot orientation="vertical">
		<TabsList aria-label="Section">
			{#each views as [id, name, Icon] (id)}
				<TabsTrigger value={id}><Icon />{name}</TabsTrigger>
			{/each}
		</TabsList>
		{#each views as [id, name] (id)}
			<TabsPanel value={id}>{name}, beside its tab.</TabsPanel>
		{/each}
	</TabsRoot>
</Story>

<Story name="Manual activation" asChild>
	<TabsRoot activationMode="manual" loop={false}>
		<TabsList aria-label="Manual">
			<TabsTrigger value="one">Arrows move</TabsTrigger>
			<TabsTrigger value="two">Space or Enter selects</TabsTrigger>
		</TabsList>
		<TabsPanel value="one">First panel.</TabsPanel>
		<TabsPanel value="two">Second panel.</TabsPanel>
	</TabsRoot>
</Story>

<Story name="Disabled" asChild>
	<TabsRoot disabled value="two">
		<TabsList aria-label="Disabled">
			<TabsTrigger value="one">One</TabsTrigger>
			<TabsTrigger value="two">Two</TabsTrigger>
		</TabsList>
		<TabsPanel value="one">First panel.</TabsPanel>
		<TabsPanel value="two">The set panel stays.</TabsPanel>
	</TabsRoot>
</Story>

<Story name="Panel content" asChild>
	<TabsRoot>
		<TabsList aria-label="Content">
			<TabsTrigger value="control">Starts with a control</TabsTrigger>
			<TabsTrigger value="text">Starts with text</TabsTrigger>
			<TabsTrigger value="kept">Kept mounted</TabsTrigger>
		</TabsList>
		<TabsPanel value="control"><button type="button">Tab comes here</button></TabsPanel>
		<TabsPanel value="text">Tab reaches the panel itself.</TabsPanel>
		<TabsPanel value="kept" forceMount><input aria-label="Keeps what you type" /></TabsPanel>
	</TabsRoot>
</Story>

<Story name="Changing tabs" asChild>
	<div class="column">
		<TabsRoot>
			<TabsList aria-label="Views">
				{#each names as name (name)}
					<TabsTrigger value={name}>{name}</TabsTrigger>
				{/each}
			</TabsList>
			{#each names as name (name)}
				<TabsPanel value={name}>{name}</TabsPanel>
			{/each}
		</TabsRoot>
		<div class="row">
			<button type="button" onclick={() => (names = [...names].reverse())}>Reverse</button>
			<button type="button" onclick={() => (names = names.slice(1))}>Remove first</button>
		</div>
	</div>
</Story>

<Story name="Composition" asChild>
	<TabsRoot>
		{#snippet child({ props })}
			<section {...props}>
				<TabsList aria-label="Own elements">
					<TabsTrigger value="a">
						{#snippet child({ selected, props })}
							<button {...props} data-own>Own button{selected ? " ✓" : ""}</button>
						{/snippet}
					</TabsTrigger>
					<TabsTrigger value="b">
						{#snippet children({ selected })}State: {selected ? "shown" : "hidden"}{/snippet}
					</TabsTrigger>
				</TabsList>
				<TabsPanel value="a">
					{#snippet child({ selected, props })}
						<article {...props}>{selected ? "Own element" : ""}</article>
					{/snippet}
				</TabsPanel>
				<TabsPanel value="b">Plain panel.</TabsPanel>
			</section>
		{/snippet}
	</TabsRoot>
</Story>

<Story name="Narrow" asChild>
	<div class="narrow">
		<TabsRoot>
			<TabsList aria-label="Many tabs">
				{#each many as name (name)}
					<TabsTrigger value={name}>{name}</TabsTrigger>
				{/each}
			</TabsList>
			{#each many as name (name)}
				<TabsPanel value={name}>{name}</TabsPanel>
			{/each}
		</TabsRoot>
	</div>
</Story>

<style>
	.column {
		display: grid;
		grid-template-columns: minmax(0, 32rem);
		justify-items: start;
		gap: 16px;
	}

	.column > :global([data-component="tabs"]) {
		justify-self: stretch;
	}

	.row {
		display: flex;
		gap: 12px;
	}

	.count {
		color: var(--ink-muted);
		font: 400 0.75rem var(--font-mono);
	}

	.narrow {
		width: 240px;
	}
</style>
