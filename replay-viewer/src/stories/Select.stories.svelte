<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import {
		SelectArrow,
		SelectContent,
		SelectContentStatic,
		SelectDescription,
		SelectError,
		SelectGroup,
		SelectGroupLabel,
		SelectItem,
		SelectLabel,
		SelectRoot,
		SelectScrollDownButton,
		SelectScrollUpButton,
		SelectSeparator,
		SelectTrigger,
		SelectValue,
		SelectViewport
	} from "#lib/components/ui/select/index.ts";

	const { Story } = defineMeta({
		title: "Components/Select",
		component: SelectRoot,
		parameters: {
			docs: {
				description: {
					component:
						"Chooses from a list. Enter, Space and the arrow keys open it, typing jumps to an option, also while it is closed, and Escape closes it. Without a `SelectLabel` the trigger needs an `aria-label`."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";

	const kinds = [
		{ value: "global", label: "Global", swatch: "var(--track-global)" },
		{ value: "world", label: "World", swatch: "var(--track-world)" },
		{ value: "subject", label: "Subject", swatch: "var(--track-subject)" }
	];
	const worlds = [
		{ value: "world", label: "world (World)" },
		{ value: "nether", label: "world_nether (World)" },
		{ value: "world-state", label: "world (State)" },
		{ value: "end", label: "world_the_end (World, empty)", disabled: true }
	];
	const many = Array.from({ length: 80 }, (_, index) => ({ value: `tick-${index}`, label: `Tick ${index * 20}` }));

	let value = $state<string>();
	let several = $state<string[]>(["global"]);
	let open = $state(false);
	let log = $state<string[]>([]);
	let submitted = $state("");
	let invalid = $state(true);

	function submit(event: SubmitEvent & { currentTarget: HTMLFormElement }) {
		event.preventDefault();
		submitted = new URLSearchParams(new FormData(event.currentTarget) as unknown as string[][]).toString();
	}
</script>

{#snippet options(list: { value: string; label: string; swatch?: string; disabled?: boolean }[])}
	{#each list as option (option.value)}
		<SelectItem value={option.value} label={option.label} disabled={option.disabled}>
			{#if option.swatch}<i style:background={option.swatch}></i>{/if}
			{option.label}
		</SelectItem>
	{/each}
{/snippet}

<Story name="Basic" asChild>
	<div class="column">
		<SelectRoot
			type="single"
			bind:value
			bind:open
			onValueChange={(next, source) => log.push(`${next} by ${source}`)}
			onOpenChange={(next) => log.push(`open ${next}`)}
			onOpenChangeComplete={(next) => log.push(`done ${next}`)}
		>
			<SelectLabel>Track</SelectLabel>
			<SelectTrigger><SelectValue placeholder="No track" /></SelectTrigger>
			<SelectContent>
				<SelectViewport>
					<SelectGroup>
						<SelectGroupLabel>Shared</SelectGroupLabel>
						<SelectItem value="all">All tracks</SelectItem>
						{@render options([kinds[0]!])}
					</SelectGroup>
					<SelectSeparator />
					<SelectGroup>
						<SelectGroupLabel>Per world</SelectGroupLabel>
						{@render options(worlds)}
					</SelectGroup>
				</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<p data-testid="value">Value: {value ?? "none"}. {log.slice(-4).join(", ")}</p>
		<div class="row">
			<button type="button" onclick={() => (value = "nether")}>Set from outside</button>
			<button type="button" onclick={() => (open = true)}>Open from outside</button>
		</div>
	</div>
</Story>

<Story name="Multiple" asChild>
	<div class="column">
		<SelectRoot type="multiple" bind:value={several}>
			<SelectLabel>Track kinds</SelectLabel>
			<SelectTrigger><SelectValue placeholder="No kinds" /></SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<p data-testid="several">Value: {several.join(", ") || "none"}</p>
		<SelectRoot type="multiple">
			<SelectLabel>Own value text</SelectLabel>
			<SelectTrigger>
				<SelectValue>
					{#snippet children({ labels, placeholder })}
						{placeholder ? "All kinds" : `${labels.length} of ${kinds.length} kinds`}
					{/snippet}
				</SelectValue>
			</SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
	</div>
</Story>

<Story name="States" asChild>
	<div class="column">
		<SelectRoot type="single" value="world">
			<SelectTrigger aria-label="Without a label"><SelectValue /></SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="single" hasDescription>
			<SelectLabel>With a description</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectDescription>Only tracks with packets are listed.</SelectDescription>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="single" {invalid} onValueChange={() => (invalid = false)}>
			<SelectLabel>Invalid until chosen</SelectLabel>
			<SelectTrigger><SelectValue placeholder="None" /></SelectTrigger>
			<SelectError>Choose a track kind.</SelectError>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="single" disabled value="state">
			<SelectLabel>Disabled</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="single" value="end">
			<SelectLabel>A long value in a narrow field</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent matchTriggerWidth={false}>
				<SelectViewport>{@render options(worlds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
	</div>
</Story>

<Story name="Behaviour" asChild>
	<div class="column">
		<SelectRoot type="single" allowDeselect loop value="world">
			<SelectLabel>Loops and clears</SelectLabel>
			<SelectTrigger><SelectValue placeholder="Cleared" /></SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="single" closeOnSelect={false}>
			<SelectLabel>Stays open</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="single" typeahead={false}>
			<SelectLabel>No typeahead</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent preventScroll>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
	</div>
</Story>

<Story name="Long list" asChild>
	<div class="column">
		<SelectRoot type="single" value="tick-40" scrollAlignment="center" items={many}>
			<SelectLabel>Tick</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent>
				<SelectScrollUpButton />
				<SelectViewport>{@render options(many)}</SelectViewport>
				<SelectScrollDownButton delay={() => 30} />
			</SelectContent>
		</SelectRoot>
	</div>
</Story>

<Story name="Form" asChild>
	<form class="column" onsubmit={submit}>
		<SelectRoot type="single" name="track" required>
			<SelectLabel>Track (required)</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="multiple" name="kind" value={["world"]}>
			<SelectLabel>Kinds</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContent>
		</SelectRoot>
		<div class="row">
			<Button type="submit" variant="primary">Submit</Button>
			<Button type="reset">Reset</Button>
		</div>
		<p data-testid="submitted">Submitted: {submitted || "nothing"}</p>
	</form>
</Story>

<Story name="Placement" asChild>
	<div class="column">
		<SelectRoot type="single">
			<SelectLabel>Above, with an arrow</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent side="top" align="center" sideOffset={2}>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
				<SelectArrow />
			</SelectContent>
		</SelectRoot>
		<SelectRoot type="single">
			<SelectLabel>To the right</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContent side="right" matchTriggerWidth={false}>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
				<SelectArrow />
			</SelectContent>
		</SelectRoot>
	</div>
</Story>

<Story name="Static content" asChild>
	<div class="column">
		<SelectRoot type="single">
			<SelectLabel>Opens in place</SelectLabel>
			<SelectTrigger><SelectValue /></SelectTrigger>
			<SelectContentStatic trapFocus>
				<SelectViewport>{@render options(kinds)}</SelectViewport>
			</SelectContentStatic>
		</SelectRoot>
		<button type="button">The next control</button>
	</div>
</Story>

<Story name="Own elements" asChild>
	<div class="column">
		<SelectRoot type="single">
			<SelectTrigger aria-label="Kind">
				{#snippet child({ props })}
					<Button {...props}><SelectValue placeholder="Choose a kind" /></Button>
				{/snippet}
			</SelectTrigger>
			<SelectContent forceMount matchTriggerWidth={false}>
				{#snippet child({ props, open: shown })}
					<div {...props} class={["slide", shown && "shown"]}>
						<SelectViewport>{@render options(kinds)}</SelectViewport>
					</div>
				{/snippet}
			</SelectContent>
		</SelectRoot>
	</div>
</Story>

<Story name="Inside a dialog" asChild>
	<div class="column">
		<dialog open class="dialog">
			<p>Escape closes the list, not what surrounds it.</p>
			<SelectRoot type="single">
				<SelectLabel>Kind</SelectLabel>
				<SelectTrigger><SelectValue /></SelectTrigger>
				<SelectContent>
					<SelectViewport>{@render options(kinds)}</SelectViewport>
				</SelectContent>
			</SelectRoot>
		</dialog>
	</div>
</Story>

<style>
	.column {
		display: flex;
		width: 16rem;
		flex-direction: column;
		gap: 1.5rem;
		margin: 6rem auto;
	}

	.row {
		display: flex;
		flex-wrap: wrap;
		gap: 0.5rem;
	}

	i {
		width: 8px;
		height: 8px;
		flex: none;
		border-radius: 2px;
	}

	.slide {
		translate: 0 -6px;
		opacity: 0;
		transition:
			opacity 200ms ease,
			translate 200ms ease;
	}

	.slide.shown {
		translate: 0;
		opacity: 1;
	}

	.dialog {
		position: static;
		margin: 0;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		padding: 1rem;
		color: var(--ink);
	}
</style>
