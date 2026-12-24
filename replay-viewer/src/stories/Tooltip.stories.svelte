<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import {
		createTether,
		TooltipArrow,
		TooltipContent,
		TooltipContentStatic,
		TooltipProvider,
		TooltipRoot,
		TooltipTrigger
	} from "#lib/components/ui/tooltip/index.ts";

	const { Story } = defineMeta({
		title: "Components/Tooltip",
		component: TooltipRoot,
		parameters: {
			docs: {
				description: {
					component:
						"A short hint next to a control. It opens after a delay on hover and at once on keyboard focus; Escape closes it. It holds no controls, never replaces a label, and does not exist on touch screens."
				}
			}
		}
	});
</script>

<script lang="ts">
	import Binary from "@lucide/svelte/icons/binary";
	import ChartColumn from "@lucide/svelte/icons/chart-column";
	import List from "@lucide/svelte/icons/list";
	import Button from "#lib/components/ui/Button.svelte";

	const views = [
		["List view", "L", List],
		["Chart view", "C", ChartColumn],
		["Raw bytes", "B", Binary]
	] as const;
	const sides = ["top", "right", "bottom", "left"] as const;
	const aligns = ["start", "center", "end"] as const;

	let open = $state(false);
	let triggerId = $state<string | null>(null);
	let log = $state<string[]>([]);

	const tether = createTether<{ tick: number; frames: number }>();
	const ticks = [
		{ tick: 200, frames: 41 },
		{ tick: 1204, frames: 318 },
		{ tick: 4800, frames: 7 }
	];

	let anchor = $state<HTMLElement | null>(null);
	let boundary = $state<HTMLElement | null>(null);
	let dialog = $state<HTMLDialogElement | null>(null);
</script>

<Story name="Basic" asChild>
	<TooltipProvider>
		<div class="row">
			{#each views as [name, key, Icon] (name)}
				<TooltipRoot>
					<TooltipTrigger>
						{#snippet child({ props })}
							<Button {...props} size="icon" aria-label={name}><Icon /></Button>
						{/snippet}
					</TooltipTrigger>
					<TooltipContent>{name} <kbd>{key}</kbd><TooltipArrow /></TooltipContent>
				</TooltipRoot>
			{/each}
		</div>
	</TooltipProvider>
</Story>

<Story name="Sides and alignment" asChild>
	<TooltipProvider delayDuration={0}>
		<div class="column">
			<div class="row">
				{#each sides as side (side)}
					<TooltipRoot>
						<TooltipTrigger class="trigger">{side}</TooltipTrigger>
						<TooltipContent {side}>Opens {side}<TooltipArrow /></TooltipContent>
					</TooltipRoot>
				{/each}
			</div>
			<div class="row">
				{#each aligns as align (align)}
					<TooltipRoot>
						<TooltipTrigger class="trigger wide">Aligned {align}</TooltipTrigger>
						<TooltipContent side="bottom" {align}>{align}<TooltipArrow /></TooltipContent>
					</TooltipRoot>
				{/each}
			</div>
			<div class="row">
				<TooltipRoot>
					<TooltipTrigger class="trigger">No arrow</TooltipTrigger>
					<TooltipContent sideOffset={8}>Eight pixels away</TooltipContent>
				</TooltipRoot>
				<TooltipRoot>
					<TooltipTrigger class="trigger">Long text</TooltipTrigger>
					<TooltipContent>
						Copies this packet, which may hold chat, inventories or player UUIDs.<TooltipArrow />
					</TooltipContent>
				</TooltipRoot>
				<TooltipRoot>
					<TooltipTrigger class="trigger">Data</TooltipTrigger>
					<TooltipContent>
						<dl>
							<dt>Frames</dt>
							<dd>318</dd>
							<dt>Payload</dt>
							<dd>41.2 KiB</dd>
						</dl>
						<TooltipArrow width={14} height={7} />
					</TooltipContent>
				</TooltipRoot>
			</div>
		</div>
	</TooltipProvider>
</Story>

<Story name="Options" asChild>
	<TooltipProvider delayDuration={600} skipDelayDuration={400}>
		<div class="row">
			<TooltipRoot>
				<TooltipTrigger class="trigger">600 ms</TooltipTrigger>
				<TooltipContent>The provider's delay<TooltipArrow /></TooltipContent>
			</TooltipRoot>
			<TooltipRoot delayDuration={0}>
				<TooltipTrigger class="trigger">At once</TooltipTrigger>
				<TooltipContent>No delay<TooltipArrow /></TooltipContent>
			</TooltipRoot>
			<TooltipRoot disableCloseOnTriggerClick>
				<TooltipTrigger class="trigger">Stays on press</TooltipTrigger>
				<TooltipContent>Pressing does not close me<TooltipArrow /></TooltipContent>
			</TooltipRoot>
			<TooltipRoot disableHoverableContent>
				<TooltipTrigger class="trigger">Not hoverable</TooltipTrigger>
				<TooltipContent>I close when you leave the button<TooltipArrow /></TooltipContent>
			</TooltipRoot>
			<TooltipRoot ignoreNonKeyboardFocus>
				<TooltipTrigger class="trigger">Keyboard focus only</TooltipTrigger>
				<TooltipContent>Hover or Tab<TooltipArrow /></TooltipContent>
			</TooltipRoot>
			<TooltipRoot disabled>
				<TooltipTrigger class="trigger">Disabled tooltip</TooltipTrigger>
				<TooltipContent>Never shown<TooltipArrow /></TooltipContent>
			</TooltipRoot>
			<TooltipRoot>
				<TooltipTrigger class="trigger" disabled>Disabled trigger</TooltipTrigger>
				<TooltipContent>Never shown<TooltipArrow /></TooltipContent>
			</TooltipRoot>
		</div>
	</TooltipProvider>
</Story>

<Story name="Controlled" asChild>
	<TooltipProvider>
		<div class="column">
			<div class="row">
				<TooltipRoot
					bind:open
					bind:triggerId
					onOpenChange={(next) => log.push(`change ${next}`)}
					onOpenChangeComplete={(next) => log.push(`complete ${next}`)}
				>
					<TooltipTrigger id="step-record" class="trigger">Record</TooltipTrigger>
					<TooltipTrigger id="step-replay" class="trigger">Replay</TooltipTrigger>
					<TooltipContent interactOutsideBehavior="ignore">Step: {triggerId}<TooltipArrow /></TooltipContent>
				</TooltipRoot>
			</div>
			<div class="row">
				<button
					type="button"
					class="trigger"
					onclick={() => {
						triggerId = "step-replay";
						open = true;
					}}
				>
					Point at Replay
				</button>
				<button type="button" class="trigger" onclick={() => (open = false)}>Close</button>
			</div>
			<p data-testid="log">Open: {open}. {log.slice(-4).join(", ")}</p>
		</div>
	</TooltipProvider>
</Story>

<Story name="One tooltip for many triggers" asChild>
	<TooltipProvider delayDuration={200}>
		<div class="column">
			<div class="row">
				{#each ticks as tick (tick.tick)}
					<TooltipTrigger {tether} payload={tick} class="trigger">Tick {tick.tick}</TooltipTrigger>
				{/each}
			</div>
			<TooltipRoot {tether}>
				{#snippet children({ payload })}
					<TooltipContent>{payload?.frames} frames at tick {payload?.tick}<TooltipArrow /></TooltipContent>
				{/snippet}
			</TooltipRoot>
		</div>
	</TooltipProvider>
</Story>

<Story name="Collisions" asChild>
	<TooltipProvider delayDuration={0}>
		<div class="column">
			<div class="row between">
				<TooltipRoot>
					<TooltipTrigger class="trigger">Edge</TooltipTrigger>
					<TooltipContent collisionPadding={8}>Shifted to stay on the screen<TooltipArrow /></TooltipContent>
				</TooltipRoot>
				<TooltipRoot>
					<TooltipTrigger class="trigger">Edge</TooltipTrigger>
					<TooltipContent collisionPadding={8}>Shifted to stay on the screen<TooltipArrow /></TooltipContent>
				</TooltipRoot>
			</div>
			<div class="scroll" bind:this={boundary}>
				<div class="tall">
					<TooltipRoot open>
						<TooltipTrigger class="trigger">Scroll me away</TooltipTrigger>
						<TooltipContent
							collisionBoundary={boundary}
							hideWhenDetached
							sticky="always"
							interactOutsideBehavior="ignore"
							escapeKeydownBehavior="ignore"
						>
							Hidden once my button is gone<TooltipArrow />
						</TooltipContent>
					</TooltipRoot>
				</div>
			</div>
		</div>
	</TooltipProvider>
</Story>

<Story name="Custom anchor" asChild>
	<TooltipProvider delayDuration={0}>
		<div class="column">
			<div class="anchor" bind:this={anchor}>The tooltip points here</div>
			<TooltipRoot>
				<TooltipTrigger class="trigger">Hover this button</TooltipTrigger>
				<TooltipContent customAnchor={anchor} side="right">Anchored elsewhere<TooltipArrow /></TooltipContent>
			</TooltipRoot>
		</div>
	</TooltipProvider>
</Story>

<Story name="Static content" asChild>
	<TooltipProvider delayDuration={0}>
		<div class="column">
			<TooltipRoot>
				<TooltipTrigger class="trigger">Static</TooltipTrigger>
				<TooltipContentStatic>Written here, shown here</TooltipContentStatic>
			</TooltipRoot>
		</div>
	</TooltipProvider>
</Story>

<Story name="Own element and transition" asChild>
	<TooltipProvider delayDuration={0}>
		<div class="row">
			<TooltipRoot>
				<TooltipTrigger class="trigger">Slides in</TooltipTrigger>
				<TooltipContent forceMount>
					{#snippet child({ props, open: shown })}
						<div {...props} class={["slide", shown && "shown"]}>My own element<TooltipArrow /></div>
					{/snippet}
				</TooltipContent>
			</TooltipRoot>
		</div>
	</TooltipProvider>
</Story>

<Story name="Inside a dialog" asChild>
	<TooltipProvider delayDuration={0}>
		<button type="button" class="trigger" onclick={() => dialog?.showModal()}>Open dialog</button>
		<dialog bind:this={dialog}>
			<p>The first Escape closes the tooltip, the second the dialog.</p>
			<TooltipRoot>
				<TooltipTrigger class="trigger">Focus me</TooltipTrigger>
				<TooltipContent>Above the dialog<TooltipArrow /></TooltipContent>
			</TooltipRoot>
		</dialog>
	</TooltipProvider>
</Story>

<style>
	.column {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 3rem;
		padding: 3rem 0;
	}

	.row {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 1rem;
		padding: 2.5rem 0;
	}

	.column > .row {
		align-self: stretch;
	}

	.between {
		align-self: stretch;
		justify-content: space-between;
		padding: 0;
	}

	:global(.trigger) {
		border: 1px solid var(--line-control);
		border-radius: var(--radius-control);
		padding: 0.4rem 0.8rem;
		cursor: pointer;
	}

	:global(.trigger.wide) {
		width: 14rem;
	}

	dl {
		display: grid;
		grid-template-columns: max-content max-content;
		gap: 0 1rem;
		margin: 0;
		font-weight: 400;
	}

	dd {
		margin: 0;
		text-align: right;
		font-family: var(--font-mono);
	}

	.scroll {
		width: 20rem;
		height: 10rem;
		overflow: auto;
		border: 1px solid var(--line);
		border-radius: var(--radius-panel);
	}

	.tall {
		display: flex;
		justify-content: center;
		height: 30rem;
		padding-top: 4rem;
		align-items: flex-start;
	}

	.anchor {
		border: 1px dashed var(--line-control);
		padding: 1rem;
	}

	.slide {
		translate: 0 6px;
		opacity: 0;
		transition:
			opacity 200ms ease,
			translate 200ms ease;
	}

	.slide.shown {
		translate: 0;
		opacity: 1;
	}

	dialog {
		margin: auto;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-panel);
		background: var(--surface-raised);
		padding: 2rem;
		color: var(--ink);
	}
</style>
