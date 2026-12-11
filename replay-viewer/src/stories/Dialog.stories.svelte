<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import {
		DialogActions,
		DialogBody,
		DialogClose,
		DialogContent,
		DialogDescription,
		DialogRoot,
		DialogTitle,
		DialogTrigger,
		type DialogSide,
		type DialogSize
	} from "#lib/components/ui/dialog/index.ts";
	import {
		SelectContent,
		SelectItem,
		SelectRoot,
		SelectTrigger,
		SelectValue,
		SelectViewport
	} from "#lib/components/ui/select/index.ts";

	const { Story } = defineMeta({
		title: "Components/Dialog",
		component: DialogRoot,
		parameters: {
			docs: {
				description: {
					component:
						"A native `dialog` with a head, a scrolling body and a bar of actions. A modal dialog keeps the focus inside and closes with Escape or a press on the backdrop; the focus returns to the trigger. Every dialog needs a `DialogTitle` or an `aria-label`."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";

	const sizes: DialogSize[] = ["small", "medium", "large", "viewport"];
	const sides: DialogSide[] = ["top", "right", "bottom", "left"];
	const rows = Array.from({ length: 60 }, (_, index) => `Packet ${index + 1}`);

	let open = $state(false);
	let log = $state<string[]>([]);
	let key = $state("");
	let returned = $state<HTMLButtonElement | null>(null);
	let field = $state<HTMLInputElement | null>(null);
</script>

<Story name="Basic" asChild>
	<div class="column">
		<DialogRoot
			bind:open
			onOpenChange={(next, reason) => log.push(`${next ? "opened" : "closed"} by ${reason}`)}
			onOpenChangeComplete={(next) => log.push(`done ${next}`)}
		>
			<DialogTrigger>Open report key</DialogTrigger>
			<DialogContent>
				<DialogTitle>Key of lag-2026-12-09.rpd</DialogTitle>
				<DialogClose />
				<form
					onsubmit={(event) => {
						event.preventDefault();
						log.push(`submitted ${key}`);
						open = false;
					}}
				>
					<DialogBody>
						<DialogDescription>
							The report is encrypted. The server showed its key in chat when it wrote the file.
						</DialogDescription>
						<label class="field">Report key <input bind:value={key} autocomplete="off" spellcheck="false" /></label>
					</DialogBody>
					<DialogActions>
						<DialogClose>Cancel</DialogClose>
						<Button type="submit" variant="primary">Open</Button>
					</DialogActions>
				</form>
			</DialogContent>
		</DialogRoot>
		<button type="button" onclick={() => (open = true)}>Open from outside</button>
		<p data-testid="log">{log.slice(-4).join(", ") || "nothing yet"}</p>
	</div>
</Story>

<Story name="Confirmation" asChild>
	<div class="column">
		<DialogRoot>
			<DialogTrigger variant="critical">Discard edits</DialogTrigger>
			<DialogContent size="small" role="alertdialog" closeOnOutsidePointer={false}>
				<DialogTitle>Discard 3 edits?</DialogTitle>
				<DialogDescription>The changes to this replay have not been saved.</DialogDescription>
				<DialogActions>
					<DialogClose>Keep editing</DialogClose>
					<DialogClose variant="critical">Discard</DialogClose>
				</DialogActions>
			</DialogContent>
		</DialogRoot>
	</div>
</Story>

<Story name="Long content" asChild>
	<div class="column">
		<DialogRoot>
			<DialogTrigger>Show the packets</DialogTrigger>
			<DialogContent size="large">
				<DialogTitle>Segment 14</DialogTitle>
				<DialogClose />
				<DialogBody>
					<ul>
						{#each rows as row (row)}<li>{row}</li>{/each}
					</ul>
				</DialogBody>
				<DialogActions><DialogClose variant="primary">Done</DialogClose></DialogActions>
			</DialogContent>
		</DialogRoot>
		<div class="tall">The page behind it does not scroll.</div>
	</div>
</Story>

<Story name="Sizes" asChild>
	<div class="column">
		{#each sizes as size (size)}
			<DialogRoot>
				<DialogTrigger>{size}</DialogTrigger>
				<DialogContent {size}>
					<DialogTitle>The {size} size</DialogTitle>
					<DialogClose />
					<DialogBody>A title that is long enough to wrap in the small size keeps clear of the cross.</DialogBody>
					<DialogActions><DialogClose>Close</DialogClose></DialogActions>
				</DialogContent>
			</DialogRoot>
		{/each}
	</div>
</Story>

<Story name="Not modal" asChild>
	<div class="column">
		<DialogRoot modal={false}>
			<DialogTrigger>Toggle the notes</DialogTrigger>
			<DialogContent size="small">
				<DialogTitle>Notes</DialogTitle>
				<DialogClose />
				<DialogBody>The page stays usable. Escape closes while this is the topmost dialog.</DialogBody>
			</DialogContent>
		</DialogRoot>
		<button type="button">A control of the page</button>
	</div>
</Story>

<Story name="At the trigger" asChild>
	<div class="row">
		{#each sides as side (side)}
			<DialogRoot modal={false}>
				<DialogTrigger size="small">{side}</DialogTrigger>
				<DialogContent size="small" position="trigger" {side} align="center" closeOnOutsidePointer>
					<DialogTitle>On the {side}</DialogTitle>
					<DialogClose />
					<DialogBody>It flips to the other side when there is no room.</DialogBody>
				</DialogContent>
			</DialogRoot>
		{/each}
	</div>
</Story>

<Story name="Nested" asChild>
	<div class="column">
		<DialogRoot>
			<DialogTrigger>Edit the segment</DialogTrigger>
			<DialogContent>
				<DialogTitle>Segment 14</DialogTitle>
				<DialogClose />
				<DialogBody>The next dialog opens on top. Escape closes only the top one.</DialogBody>
				<DialogActions>
					<DialogRoot>
						<DialogTrigger variant="critical">Delete</DialogTrigger>
						<DialogContent size="small">
							<DialogTitle>Delete segment 14?</DialogTitle>
							<DialogDescription>This cannot be undone.</DialogDescription>
							<DialogActions>
								<DialogClose>Cancel</DialogClose>
								<DialogClose variant="critical">Delete</DialogClose>
							</DialogActions>
						</DialogContent>
					</DialogRoot>
					<DialogClose variant="primary">Done</DialogClose>
				</DialogActions>
			</DialogContent>
		</DialogRoot>
	</div>
</Story>

<Story name="With a select" asChild>
	<div class="column">
		<DialogRoot>
			<DialogTrigger>Filter the packets</DialogTrigger>
			<DialogContent size="small">
				<DialogTitle>Filter</DialogTitle>
				<DialogClose />
				<DialogBody>
					<SelectRoot type="single">
						<SelectTrigger aria-label="Direction"><SelectValue placeholder="Direction" /></SelectTrigger>
						<SelectContent>
							<SelectViewport>
								<SelectItem value="in">Serverbound</SelectItem>
								<SelectItem value="out">Clientbound</SelectItem>
							</SelectViewport>
						</SelectContent>
					</SelectRoot>
				</DialogBody>
				<DialogActions><DialogClose variant="primary">Apply</DialogClose></DialogActions>
			</DialogContent>
		</DialogRoot>
	</div>
</Story>

<Story name="Focus" asChild>
	<div class="column">
		<DialogRoot>
			<DialogTrigger>Focus the second field</DialogTrigger>
			<DialogContent initialFocus={() => field} returnFocus={() => returned}>
				<DialogTitle>Focus</DialogTitle>
				<DialogClose />
				<DialogBody>
					<label class="field">First <input /></label>
					<label class="field">Second <input bind:this={field} /></label>
				</DialogBody>
			</DialogContent>
		</DialogRoot>
		<button type="button" bind:this={returned}>Focus returns here</button>
		<DialogRoot>
			<DialogTrigger>Stays on Escape</DialogTrigger>
			<DialogContent closeOnEscape={false} closeOnOutsidePointer={false} restoreFocus={false}>
				<DialogTitle>Only its buttons close it</DialogTitle>
				<DialogActions><DialogClose variant="primary">Close</DialogClose></DialogActions>
			</DialogContent>
		</DialogRoot>
	</div>
</Story>

<Story name="Own elements" asChild>
	<div class="column">
		<DialogRoot>
			<DialogTrigger>
				{#snippet child({ props })}
					<button {...props} class="plain">An own button element</button>
				{/snippet}
			</DialogTrigger>
			<DialogContent aria-label="Without a visible title" forceMount>
				<DialogBody>
					<p>This dialog is named by <code>aria-label</code> and keeps its content while closed.</p>
					<label class="field">Kept <input /></label>
				</DialogBody>
				<DialogActions>
					<form method="dialog"><Button type="submit">Close with a form</Button></form>
				</DialogActions>
			</DialogContent>
		</DialogRoot>
	</div>
</Story>

<style>
	.column {
		display: flex;
		flex-direction: column;
		align-items: flex-start;
		gap: 1rem;
		padding: 2rem;
	}

	.row {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 1rem;
		margin-block: 14rem;
	}

	.field {
		display: flex;
		flex-direction: column;
		gap: 4px;
		margin-block-start: 1rem;
	}

	input {
		border: 1px solid var(--line-control);
		border-radius: var(--radius-control);
		background: var(--surface-page);
		padding: 6px 10px;
		color: var(--ink);
	}

	ul {
		margin: 0;
		padding-inline-start: 1.25rem;
	}

	.tall {
		height: 120vh;
	}

	.plain {
		border: 1px dashed var(--line-control);
		background: transparent;
		padding: 6px 10px;
		color: var(--ink);
	}
</style>
