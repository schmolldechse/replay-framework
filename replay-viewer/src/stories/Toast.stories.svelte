<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import { ToastProvider, ToastViewport } from "#lib/components/ui/toast/index.ts";

	const { Story } = defineMeta({
		title: "Components/Toast",
		component: ToastViewport
	});
</script>

<script lang="ts">
	import Button from "#lib/components/ui/Button.svelte";
	import {
		DialogActions,
		DialogClose,
		DialogContent,
		DialogRoot,
		DialogTitle,
		DialogTrigger
	} from "#lib/components/ui/dialog/index.ts";
	import {
		createToastController,
		ToastClose,
		ToastContent,
		ToastDescription,
		ToastRoot,
		ToastTitle,
		type ToastPosition,
		type ToastVariant
	} from "#lib/components/ui/toast/index.ts";

	const toast = createToastController();

	let log = $state<string[]>([]);
	const note = (line: string) => (log = [...log.slice(-3), line]);

	const VARIANTS: Record<ToastVariant, [string, string]> = {
		neutral: ["Marker removed", ""],
		info: ["A newer report exists", "Written 4 minutes ago by the same server."],
		success: ["Report copied", "lag-2026-12-09.rpd is in the clipboard."],
		warning: ["2 packets are unknown", "The report comes from a newer version."],
		error: ["Segment 14 not loaded", "The file ends in the middle of a frame."],
		loading: ["Decrypting report", "38.2 MB"]
	};

	function show(variant: ToastVariant) {
		const [title, description] = VARIANTS[variant];
		toast.add({
			variant,
			title,
			description: description || undefined,
			onClose: () => note(`closed ${variant}`),
			onRemove: () => note(`removed ${variant}`)
		});
	}

	const save = (fails: boolean) =>
		new Promise<number>((resolve, reject) => setTimeout(() => (fails ? reject(new Error("full")) : resolve(3)), 2000));

	function promise(fails: boolean) {
		toast
			.promise(save(fails), {
				loading: "Saving",
				success: (count) => `${count} edits saved`,
				error: (error) => ({ title: "Not saved", description: (error as Error).message })
			})
			.catch(() => note("rejected"));
	}

	let anchor = $state<HTMLElement | null>(null);

	const POSITIONS: ToastPosition[] = ["top-start", "top-end", "bottom-start", "bottom-end"];
	let position = $state<ToastPosition>("bottom-end");
</script>

<Story name="Variants" asChild>
	<ToastProvider controller={toast}>
		<div class="row">
			{#each Object.keys(VARIANTS) as variant (variant)}
				<Button onclick={() => show(variant as ToastVariant)}>{variant}</Button>
			{/each}
			<Button variant="text" onclick={() => toast.dismissAll()}>Dismiss all</Button>
		</div>
		<p data-testid="log">{log.join(", ")}</p>
		<ToastViewport />
	</ToastProvider>
</Story>

<Story name="Action and updates" asChild>
	<ToastProvider controller={toast}>
		<div class="row">
			<Button onclick={() => toast.add({ title: "Marker removed", action: { label: "Undo", onAction: () => note("undone") } })}>
				With an action
			</Button>
			<Button
				onclick={() =>
					toast.add({
						variant: "error",
						title: "Upload failed",
						description: "The connection was lost.",
						priority: "high",
						action: { label: "Retry", onAction: () => new Promise((done) => setTimeout(done, 1500)) }
					})}
			>
				Slow action
			</Button>
			<Button onclick={() => toast.add({ id: "count", title: `Copied at ${new Date().toLocaleTimeString()}` })}>
				Same id again
			</Button>
			<Button onclick={() => promise(false)}>Promise</Button>
			<Button onclick={() => promise(true)}>Promise that fails</Button>
			<Button onclick={() => toast.add({ title: "Stays", duration: null, dismissible: false, id: "fixed" })}>
				Not dismissible
			</Button>
			<Button variant="text" onclick={() => toast.dismiss("fixed")}>Dismiss it</Button>
		</div>
		<p data-testid="log">{log.join(", ")}</p>
		<ToastViewport />
	</ToastProvider>
</Story>

<Story name="Positions and limit" asChild>
	<ToastProvider controller={toast} limit={2} defaultDuration={8000}>
		<div class="row middle">
			{#each POSITIONS as option (option)}
				<Button
					onclick={() => {
						position = option;
						toast.add({ title: `At ${option}`, description: `Toast ${toast.toasts.length + 1}` });
					}}
				>
					{option}
				</Button>
			{/each}
		</div>
		<ToastViewport {position} />
	</ToastProvider>
</Story>

<Story name="At an element" asChild>
	<ToastProvider controller={toast}>
		<div class="row middle">
			<button type="button" class="plain" bind:this={anchor}>lag-2026-12-09.rpd</button>
			{#each ["top", "right", "bottom", "left"] as const as side (side)}
				<Button onclick={() => toast.add({ id: "at", title: "Copied", positioner: { anchor: () => anchor, side } })}>
					{side}
				</Button>
			{/each}
		</div>
		<ToastViewport />
	</ToastProvider>
</Story>

<Story name="Own content" asChild>
	<ToastProvider controller={toast}>
		<div class="row">
			<Button onclick={() => toast.add({ title: "Export", data: { bytes: "38.2 MB" }, duration: null })}>Own parts</Button>
		</div>
		<ToastViewport>
			{#snippet children(record)}
				<ToastRoot toast={record} swipeDirection="right">
					<ToastContent icon={false}>
						<ToastTitle>{record.title} finished</ToastTitle>
						<ToastDescription>{(record.data as { bytes: string } | undefined)?.bytes}</ToastDescription>
						<ToastClose />
					</ToastContent>
				</ToastRoot>
			{/snippet}
		</ToastViewport>
	</ToastProvider>
</Story>

<Story name="With a dialog" asChild>
	<ToastProvider controller={toast}>
		<div class="row">
			<DialogRoot>
				<DialogTrigger>Open a dialog</DialogTrigger>
				<DialogContent size="small">
					<DialogTitle>Export</DialogTitle>
					<DialogClose />
					<DialogActions>
						<Button onclick={() => show("success")}>Show a toast</Button>
						<DialogClose variant="primary">Done</DialogClose>
					</DialogActions>
				</DialogContent>
			</DialogRoot>
		</div>
		<ToastViewport />
	</ToastProvider>
</Story>

<style>
	.row {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.75rem;
		padding: 2rem;
	}

	.middle {
		justify-content: center;
		margin-block-start: 12rem;
	}

	p {
		padding-inline: 2rem;
		color: var(--ink-muted);
	}

	.plain {
		border: 1px dashed var(--line-control);
		border-radius: var(--radius-control);
		background: transparent;
		padding: 6px 10px;
		color: var(--ink);
		font-family: var(--font-mono);
	}
</style>
