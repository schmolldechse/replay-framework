<script lang="ts">
	// Editing the metadata of a replay on a running server: the form, and beside
	// it the change that waits for its confirmation and the history.
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import CircleCheck from "@lucide/svelte/icons/circle-check";
	import Info from "@lucide/svelte/icons/info";
	import RotateCcw from "@lucide/svelte/icons/rotate-ccw";
	import { onDestroy, untrack } from "svelte";
	import { MediaQuery, SvelteSet } from "svelte/reactivity";
	import { beforeNavigate, goto } from "$app/navigation";
	import { page } from "$app/state";
	import ConfirmPanel from "#lib/components/edit/ConfirmPanel.svelte";
	import MetadataForm from "#lib/components/edit/MetadataForm.svelte";
	import RevisionList from "#lib/components/edit/RevisionList.svelte";
	import { AppShell, ShellFile, ShellStatus } from "#lib/components/shell/index.ts";
	import Button from "#lib/components/ui/Button.svelte";
	import {
		DialogActions,
		DialogBody,
		DialogClose,
		DialogContent,
		DialogDescription,
		DialogRoot,
		DialogTitle
	} from "#lib/components/ui/dialog/index.ts";
	import { TabsList, TabsPanel, TabsRoot, TabsTrigger } from "#lib/components/ui/tabs/index.ts";
	import { EditorClient } from "#lib/edit/client.ts";
	import { EditorController, type EditorState } from "#lib/edit/controller.ts";
	import { dirty } from "#lib/edit/form.ts";
	import type { HistoryRevision } from "#lib/generated/editor.ts";
	import { keyOf } from "#lib/link.ts";
	import { relayUrl } from "#lib/session/link.ts";
	import type { PageProps } from "./$types";

	let { params }: PageProps = $props();

	let editor = $state.raw<EditorState>({
		phase: "connecting",
		saving: false,
		history: { revisions: [], loading: false }
	});
	let tab = $state("metadata");
	const open = new SvelteSet<string>();

	const narrow = new MediaQuery("max-width: 56rem");

	// The layout renders the page anew for another link, so this one is read once.
	const link = untrack(() => ({ session: params.session, key: keyOf(page.url.hash) ?? "" }));
	const controller = new EditorController(
		() => EditorClient.connect(link, { url: relayUrl(location.href, link.session) }),
		(state) => (editor = state)
	);
	void controller.connect();
	onDestroy(() => controller.close());

	const form = $derived(editor.form);
	const ended = $derived(editor.phase === "ended");
	const locked = $derived(editor.phase !== "open");

	const status = $derived(
		editor.phase === "open"
			? { variant: "success" as const, label: "Connected" }
			: ended
				? { variant: "warning" as const, label: "Ended" }
				: { variant: "neutral" as const, label: "Connecting" }
	);

	// Leaving would lose edits that are not written yet.
	const unsaved = $derived(form !== undefined && dirty(form));
	/** Where the person wanted to go, while they are asked whether to. */
	let leaving = $state.raw<URL>();
	let left = false;

	beforeNavigate(({ cancel, to, type }) => {
		if (!unsaved || left) return;
		// A closed tab or a reload is asked about by the browser itself.
		cancel();
		if (type !== "leave" && to) leaving = to.url;
	});

	function leave() {
		const target = leaving!;
		left = true;
		leaving = undefined;
		if (target.origin === location.origin) void goto(target);
		else location.assign(target);
	}

	function take(revision: HistoryRevision) {
		controller.take(revision);
		tab = "metadata";
	}
</script>

{#snippet context()}
	{#if form}
		<ShellFile kind="replay" value={form.base.replayId} short={form.base.replayId.slice(0, 8)} />
	{/if}
	<ShellStatus variant={status.variant} label={status.label} />
{/snippet}

{#snippet fields()}
	{#if form}
		<MetadataForm
			{form}
			{open}
			disabled={locked}
			saving={editor.saving}
			onedit={(change) => controller.edit(change)}
			onsave={() => controller.save()}
		/>
	{/if}
{/snippet}

{#snippet history()}
	{#if form}
		<RevisionList
			history={editor.history}
			current={form.base.revision}
			disabled={locked}
			ontake={take}
			onmore={() => controller.loadHistory()}
		/>
	{/if}
{/snippet}

<AppShell area="Editor" width="wide" {context}>
	<div data-editor>
		<h1>Metadata editor</h1>

		{#if editor.phase === "connecting" && !form}
			<p data-muted role="status">Connecting to the server</p>
		{:else if ended}
			<div data-banner="warning" role="alert">
				<CircleAlert size={18} aria-hidden="true" />
				<span>{editor.message}{form ? " What the form holds stays here to copy." : ""}</span>
				{#if editor.end === "CONNECTION_LOST"}
					<Button onclick={() => controller.connect()}><RotateCcw aria-hidden="true" />Reconnect</Button>
				{/if}
			</div>
		{/if}

		{#if editor.notice}
			<div data-banner={editor.notice.tone} role="status">
				{#if editor.notice.tone === "done"}
					<CircleCheck size={18} aria-hidden="true" />
				{:else if editor.notice.tone === "problem"}
					<CircleAlert size={18} aria-hidden="true" />
				{:else}
					<Info size={18} aria-hidden="true" />
				{/if}
				<span>{editor.notice.text}</span>
			</div>
		{/if}

		{#if form}
			{#if narrow.current}
				{#if editor.pending}<ConfirmPanel pending={editor.pending} ended={locked} />{/if}
				<TabsRoot value={tab} onValueChange={(next) => (tab = next)}>
					<TabsList aria-label="Metadata and history">
						<TabsTrigger value="metadata">Metadata</TabsTrigger>
						<TabsTrigger value="history">History</TabsTrigger>
					</TabsList>
					<TabsPanel value="metadata">{@render fields()}</TabsPanel>
					<TabsPanel value="history">{@render history()}</TabsPanel>
				</TabsRoot>
			{:else}
				<div data-columns>
					{@render fields()}
					<aside>
						{#if editor.pending}<ConfirmPanel pending={editor.pending} ended={locked} />{/if}
						{@render history()}
					</aside>
				</div>
			{/if}

			<p data-muted data-privacy>
				Anyone with this link can read the metadata and propose changes. Only a confirmation on the server writes them.
			</p>
		{/if}
	</div>

	<DialogRoot open={leaving !== undefined} onOpenChange={(next) => !next && (leaving = undefined)}>
		<DialogContent size="small">
			<DialogTitle>Leave the editor?</DialogTitle>
			<DialogClose />
			<DialogBody>
				<DialogDescription>Edits that are not written yet are lost.</DialogDescription>
			</DialogBody>
			<DialogActions>
				<DialogClose>Stay</DialogClose>
				<Button variant="critical" onclick={leave}>Leave</Button>
			</DialogActions>
		</DialogContent>
	</DialogRoot>
</AppShell>

<style>
	[data-editor] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 1fr);
		gap: 16px;
	}

	/* The header says where one is. */
	h1 {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	p {
		margin: 0;
	}

	[data-muted] {
		color: var(--ink-muted);
	}

	[data-privacy] {
		font-size: 0.8125rem;
	}

	[data-banner] {
		--signal: var(--line-control);
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 12px;
		border-left: 3px solid var(--signal);
		padding: 4px 0 4px 14px;
	}

	[data-banner="warning"] {
		--signal: var(--warning);
	}

	[data-banner="done"] {
		--signal: var(--healthy);
	}

	[data-banner="problem"] {
		--signal: var(--failure);
	}

	[data-banner] > :global(svg) {
		flex: none;
		color: var(--signal);
	}

	[data-banner] span {
		min-width: 0;
		flex: 1 1 14rem;
		overflow-wrap: anywhere;
	}

	[data-columns] {
		display: grid;
		min-width: 0;
		grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
		align-items: start;
		gap: 24px;
	}

	/* The confirmation and the history stay in sight beside a long form. */
	aside {
		position: sticky;
		top: 12px;
		display: flex;
		min-width: 0;
		max-height: calc(100dvh - 24px);
		flex-direction: column;
		gap: 16px;
		overflow: auto;
		/* The history is a list of its own height: it fills what the confirmation leaves. */
		--revisions-height: none;
	}

	aside > :global([data-history]) {
		flex: 1 1 auto;
		min-height: 16rem;
	}
</style>
