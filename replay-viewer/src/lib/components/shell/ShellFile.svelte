<script lang="ts">
	// What is open, in the header: shortened, whole in the tooltip, copied by a press.
	import Check from "@lucide/svelte/icons/check";
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import Copy from "@lucide/svelte/icons/copy";
	import { TooltipArrow, TooltipContent, TooltipRoot, TooltipTrigger } from "../ui/tooltip/index.ts";
	import type { ShellFileProps } from "./types.ts";

	let { value, short, kind }: ShellFileProps = $props();

	// The answer to a press is in the header itself: touch screens have no tooltip.
	let copy = $state<"idle" | "copied" | "failed">("idle");
	let timer: ReturnType<typeof setTimeout> | undefined;

	const answers = { idle: "", copied: "Copied", failed: "Copying failed" };

	async function press() {
		try {
			await navigator.clipboard.writeText(value);
			copy = "copied";
		} catch {
			copy = "failed";
		}
		clearTimeout(timer);
		timer = setTimeout(() => (copy = "idle"), 2000);
	}
</script>

<TooltipRoot disableCloseOnTriggerClick>
	<TooltipTrigger data-shell-file data-copy={copy} aria-label={`Copy ${kind ? `${kind} ` : ""}${value}`} onclick={press}>
		{#if kind}<span data-shell-file-kind>{kind}</span>{/if}
		<span data-shell-file-value>{short ?? value}</span>
		<!-- All three lie on one another, so that one can fade into the next. -->
		<span data-shell-file-mark aria-hidden="true">
			<Copy size={14} data-mark-of="idle" />
			<Check size={14} data-mark-of="copied" />
			<CircleAlert size={14} data-mark-of="failed" />
		</span>
	</TooltipTrigger>
	<TooltipContent side="bottom">
		<span data-shell-file-full>{value}</span>
		<span>{answers[copy] || "Press to copy"}</span>
		<TooltipArrow />
	</TooltipContent>
</TooltipRoot>
<span data-shell-file-answer role="status">{answers[copy]}</span>

<style>
	:global([data-shell-file]) {
		display: inline-flex;
		min-width: 0;
		min-height: 28px;
		align-items: center;
		gap: 6px;
		border: 0;
		border-radius: var(--radius-control);
		background: transparent;
		padding: 0 4px;
		color: var(--ink-muted);
		font: 0.75rem var(--font-mono);
		white-space: nowrap;
		cursor: pointer;
	}

	:global([data-shell-file]:hover) {
		color: var(--ink);
	}

	[data-shell-file-value] {
		min-width: 0;
		max-width: 16rem;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	[data-shell-file-mark] {
		display: inline-grid;
		flex: none;
	}

	[data-shell-file-mark] > :global(svg) {
		grid-area: 1 / 1;
		opacity: 0;
		scale: 0.4;
		rotate: -45deg;
		transition:
			opacity 160ms ease,
			scale 240ms cubic-bezier(0.34, 1.56, 0.64, 1),
			rotate 240ms ease;
	}

	:global([data-shell-file][data-copy="idle"] [data-mark-of="idle"]),
	:global([data-shell-file][data-copy="copied"] [data-mark-of="copied"]),
	:global([data-shell-file][data-copy="failed"] [data-mark-of="failed"]) {
		opacity: 1;
		scale: 1;
		rotate: 0deg;
	}

	@media (prefers-reduced-motion: reduce) {
		[data-shell-file-mark] > :global(svg) {
			transition: none;
		}
	}

	:global([data-shell-file][data-copy="copied"]) [data-shell-file-mark] {
		color: var(--healthy-text);
	}

	:global([data-shell-file][data-copy="failed"]) [data-shell-file-mark] {
		color: var(--failure-text);
	}

	[data-shell-file-answer] {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	/* Room for an id of 36 characters in one line. */
	:global([data-component]:has(> [data-shell-file-full])) {
		max-width: min(22rem, 100vw - 24px);
	}

	[data-shell-file-full] {
		display: block;
		font-family: var(--font-mono);
		overflow-wrap: anywhere;
		user-select: all;
	}

	@media (pointer: coarse) {
		:global([data-shell-file]) {
			min-height: 44px;
		}
	}
</style>
