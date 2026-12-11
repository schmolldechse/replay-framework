<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import {
		ComboboxArrow,
		ComboboxContent,
		ComboboxContentStatic,
		ComboboxControl,
		ComboboxDescription,
		ComboboxEmpty,
		ComboboxError,
		ComboboxGroup,
		ComboboxGroupHeading,
		ComboboxInput,
		ComboboxItem,
		ComboboxLabel,
		ComboboxRoot,
		ComboboxScrollDownButton,
		ComboboxScrollUpButton,
		ComboboxTokens,
		ComboboxTrigger,
		ComboboxViewport
	} from "#lib/components/ui/combobox/index.ts";

	const { Story } = defineMeta({
		title: "Components/Combobox",
		component: ComboboxRoot,
		parameters: {
			docs: {
				description: {
					component:
						"Chooses from a list that is searched by typing. The arrow keys move through the list, Enter chooses, Escape closes it and then empties the field, and Backspace in an empty field removes the last value. The component hides no item itself: filter them with `inputValue`."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Search from "@lucide/svelte/icons/search";
	import Button from "#lib/components/ui/Button.svelte";

	const groups = [
		{ name: "Entities", types: ["add_entity", "remove_entities", "set_entity_motion", "set_entity_data", "rotate_head"] },
		{ name: "World", types: ["block_update", "level_chunk_with_light", "level_particles", "sound", "explode"] },
		{ name: "Players", types: ["system_chat", "player_info_update", "container_set_content"] }
	];
	const all = groups.flatMap((group) => group.types);
	const many = Array.from({ length: 80 }, (_, index) => `custom_payload_${index}`);

	const matching = (list: string[], query: string) => list.filter((type) => type.includes(query.trim().toLowerCase()));

	let chosen = $state<string[]>(["set_entity_motion"]);
	let query = $state("");
	let one = $state<string>();
	let oneQuery = $state("");
	let log = $state<string[]>([]);
	let submitted = $state("");
	let longQuery = $state("");
	let fixed = $state<string[]>(["set_entity_motion", "sound"]);
	let missing = $state<string[]>([]);

	function submit(event: SubmitEvent & { currentTarget: HTMLFormElement }) {
		event.preventDefault();
		submitted = new URLSearchParams(new FormData(event.currentTarget) as unknown as string[][]).toString();
	}
</script>

{#snippet items(list: string[])}
	{#each list as type (type)}
		<ComboboxItem value={type}><code>{type}</code></ComboboxItem>
	{/each}
{/snippet}

{#snippet field(placeholder: string)}
	<ComboboxControl>
		<Search size={16} aria-hidden="true" />
		<ComboboxTokens />
		<ComboboxInput {placeholder} />
	</ComboboxControl>
{/snippet}

<Story name="Several values" asChild>
	<div class="column">
		<ComboboxRoot
			type="multiple"
			bind:value={chosen}
			bind:inputValue={query}
			onValueChange={(next, source) => log.push(`${next.length} by ${source}`)}
			onOpenChange={(next) => log.push(`open ${next}`)}
		>
			<ComboboxLabel>Packet types</ComboboxLabel>
			{@render field("Search types")}
			<ComboboxContent>
				<ComboboxViewport>
					{#each groups as group (group.name)}
						{@const found = matching(group.types, query)}
						{#if found.length}
							<ComboboxGroup>
								<ComboboxGroupHeading>{group.name}</ComboboxGroupHeading>
								{@render items(found)}
							</ComboboxGroup>
						{/if}
					{/each}
				</ComboboxViewport>
				<ComboboxEmpty>No type matches.</ComboboxEmpty>
			</ComboboxContent>
		</ComboboxRoot>
		<p>Value: {chosen.join(", ") || "none"}</p>
		<p>{log.slice(-4).join(" · ")}</p>
	</div>
</Story>

<Story name="One value, with a trigger" asChild>
	<div class="column">
		<ComboboxRoot type="single" bind:value={one} bind:inputValue={oneQuery} loop>
			<ComboboxLabel>Packet type</ComboboxLabel>
			<ComboboxControl>
				<ComboboxInput placeholder="Search types" />
				<ComboboxTrigger />
			</ComboboxControl>
			<ComboboxContent>
				<ComboboxViewport>{@render items(matching(all, oneQuery))}</ComboboxViewport>
				<ComboboxEmpty>No type matches.</ComboboxEmpty>
			</ComboboxContent>
		</ComboboxRoot>
		<p>Value: {one ?? "none"}</p>
	</div>
</Story>

<Story name="Long list with scroll buttons and an arrow" asChild>
	<div class="column">
		<ComboboxRoot type="multiple" bind:inputValue={longQuery} scrollAlignment="center">
			<ComboboxLabel>Payload</ComboboxLabel>
			{@render field("Search 80 types")}
			<ComboboxContent sideOffset={8} preventScroll>
				<ComboboxArrow />
				<ComboboxScrollUpButton />
				<ComboboxViewport>{@render items(matching(many, longQuery))}</ComboboxViewport>
				<ComboboxScrollDownButton />
				<ComboboxEmpty>No type matches.</ComboboxEmpty>
			</ComboboxContent>
		</ComboboxRoot>
	</div>
</Story>

<Story name="States" asChild>
	<div class="column">
		<ComboboxRoot type="multiple" bind:value={fixed} readonly>
			<ComboboxLabel>Read-only</ComboboxLabel>
			{@render field("")}
		</ComboboxRoot>
		<ComboboxRoot type="multiple" value={["set_entity_motion", "sound"]} disabled>
			<ComboboxLabel>Disabled</ComboboxLabel>
			{@render field("Search types")}
		</ComboboxRoot>
		<ComboboxRoot type="multiple" bind:value={missing} invalid={missing.length === 0} hasDescription>
			<ComboboxLabel>Required</ComboboxLabel>
			{@render field("Search types")}
			<ComboboxDescription>Choose what to list.</ComboboxDescription>
			<ComboboxError>Choose at least one type.</ComboboxError>
			<ComboboxContent>
				<ComboboxViewport>{@render items(all.slice(0, 4))}</ComboboxViewport>
			</ComboboxContent>
		</ComboboxRoot>
		<ComboboxRoot type="multiple" value={["level_chunk_with_light", "add_entity", "player_info_update", "explode"]}>
			<ComboboxLabel>Many values</ComboboxLabel>
			{@render field("Add another")}
		</ComboboxRoot>
	</div>
</Story>

<Story name="Disabled option and values from items" asChild>
	<div class="column">
		<!-- The tokens know their words before the list was ever rendered. -->
		<ComboboxRoot type="multiple" value={["tick"]} items={[{ value: "tick", label: "Tick time" }]}>
			<ComboboxLabel>Measures</ComboboxLabel>
			{@render field("Add a measure")}
			<ComboboxContent>
				<ComboboxViewport>
					<ComboboxItem value="tick" label="Tick time">Tick time</ComboboxItem>
					<ComboboxItem value="bytes">Bytes</ComboboxItem>
					<ComboboxItem value="memory" disabled>Memory (not recorded)</ComboboxItem>
				</ComboboxViewport>
			</ComboboxContent>
		</ComboboxRoot>
	</div>
</Story>

<Story name="List in place" asChild>
	<div class="column">
		<ComboboxRoot type="multiple">
			<ComboboxLabel>Packet types</ComboboxLabel>
			{@render field("Search types")}
			<ComboboxContentStatic>
				<ComboboxViewport>{@render items(all.slice(0, 5))}</ComboboxViewport>
			</ComboboxContentStatic>
		</ComboboxRoot>
	</div>
</Story>

<Story name="In a form" asChild>
	<form class="column" onsubmit={submit}>
		<ComboboxRoot type="multiple" name="type" value={["sound"]} required>
			<ComboboxLabel>Packet types</ComboboxLabel>
			{@render field("Search types")}
			<ComboboxContent>
				<ComboboxViewport>{@render items(all)}</ComboboxViewport>
			</ComboboxContent>
		</ComboboxRoot>
		<Button type="submit" variant="primary">Submit</Button>
		<Button type="reset">Reset</Button>
		<p>{submitted}</p>
	</form>
</Story>

<style>
	.column {
		display: grid;
		max-width: 22rem;
		gap: 16px;
	}

	p {
		margin: 0;
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}

	code {
		font-size: 0.8125rem;
	}
</style>
