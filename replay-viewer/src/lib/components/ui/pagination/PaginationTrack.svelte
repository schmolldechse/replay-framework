<script lang="ts">
	import { pageAt, playheadTarget, trackFill } from "./helpers.ts";
	import { getPaginationContext } from "./pagination-context.svelte.ts";
	import type { PaginationTrackProps } from "./types.ts";

	let {
		variant = "line",
		playhead,
		label = "Page",
		getValueText = (page, pageCount) => `Page ${page} of ${pageCount}`,
		class: className,
		style,
		child,
		ref = $bindable(null),
		onpointerdown,
		onpointermove,
		onpointerup,
		onpointercancel,
		onkeydown,
		onkeyup,
		onblur,
		...restProps
	}: PaginationTrackProps = $props();

	const pagination = getPaginationContext("PaginationTrack");

	const operable = $derived(playhead ?? variant === "line");
	const unavailable = $derived(pagination.disabled || pagination.pageCount < 2);

	// The page under the playhead while it is dragged or a key is held. It is
	// taken over on release, so that the pages passed by are not loaded.
	let preview = $state<number | null>(null);
	let dragging = $state(false);

	const shown = $derived(preview ?? pagination.page);
	const fill = $derived(
		trackFill(shown, pagination.pageCount, variant === "edge" ? "block" : operable ? "playhead" : "progress")
	);

	function end(take: boolean) {
		const target = preview;
		preview = null;
		dragging = false;
		if (take && target !== null) pagination.go(target);
	}

	type PointerOnTrack = PointerEvent & { currentTarget: HTMLDivElement };

	function pageUnder(event: PointerOnTrack) {
		const box = event.currentTarget.getBoundingClientRect();
		const share =
			pagination.orientation === "vertical" ? (event.clientY - box.top) / box.height : (event.clientX - box.left) / box.width;
		return pageAt(share, pagination.pageCount);
	}

	function pointerdown(event: PointerOnTrack) {
		onpointerdown?.(event);
		if (event.defaultPrevented || !operable || unavailable || event.button !== 0) return;
		event.preventDefault();
		// Focused for Escape, without drawing a ring after a press with the pointer.
		event.currentTarget.focus({ preventScroll: true, focusVisible: false } as FocusOptions);
		event.currentTarget.setPointerCapture(event.pointerId);
		dragging = true;
		preview = pageUnder(event);
	}

	function pointermove(event: PointerOnTrack) {
		onpointermove?.(event);
		if (dragging) preview = pageUnder(event);
	}

	function pointerup(event: PointerOnTrack) {
		onpointerup?.(event);
		if (dragging) end(true);
	}

	function pointercancel(event: PointerOnTrack) {
		onpointercancel?.(event);
		if (dragging) end(false);
	}

	function keydown(event: KeyboardEvent & { currentTarget: HTMLDivElement }) {
		onkeydown?.(event);
		if (event.defaultPrevented || !operable || unavailable) return;

		if (event.key === "Escape" && preview !== null) {
			// Only the move is given up, not a dialog around the track.
			event.preventDefault();
			event.stopPropagation();
			end(false);
			return;
		}
		if (event.altKey || event.ctrlKey || event.metaKey) return;

		const target = playheadTarget(event.key, shown, pagination.pageCount);
		if (target === null) return;
		event.preventDefault();
		// The triggers of the pagination have their own arrow keys.
		event.stopPropagation();
		preview = target;
	}

	function keyup(event: KeyboardEvent & { currentTarget: HTMLDivElement }) {
		onkeyup?.(event);
		if (!dragging && playheadTarget(event.key, shown, pagination.pageCount) !== null) end(true);
	}

	function blur(event: FocusEvent & { currentTarget: HTMLDivElement }) {
		onblur?.(event);
		if (!dragging) end(true);
	}

	const attributes = $derived({
		...restProps,
		class: className,
		style: `--pagination-start: ${fill.start}%; --pagination-size: ${fill.size}%; --pagination-at: ${fill.at}%; ${style ?? ""}`,
		"data-component": "pagination-track",
		"data-variant": variant,
		"data-orientation": pagination.orientation,
		"data-playhead": operable ? "" : undefined,
		"data-dragging": dragging ? "" : undefined,
		"data-disabled": pagination.disabled ? "" : undefined,
		...(operable
			? {
					role: "slider",
					tabindex: unavailable ? -1 : 0,
					"aria-label": label,
					"aria-orientation": pagination.orientation,
					"aria-valuemin": 1,
					"aria-valuemax": Math.max(pagination.pageCount, 1),
					"aria-valuenow": Math.max(shown, 1),
					"aria-valuetext": getValueText(shown, pagination.pageCount),
					"aria-disabled": unavailable ? true : undefined,
					onpointerdown: pointerdown,
					onpointermove: pointermove,
					onpointerup: pointerup,
					onpointercancel: pointercancel,
					onkeydown: keydown,
					onkeyup: keyup,
					onblur: blur
				}
			: // The pages already show the position.
				{ "aria-hidden": true })
	});
</script>

{#if child}
	{@render child({ page: shown, pageCount: pagination.pageCount, props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		<span data-pagination-rail></span>
		<span data-pagination-fill></span>
		{#if operable && pagination.pageCount > 1}
			<span data-pagination-head></span>
			{#if preview !== null}
				<span data-pagination-bubble aria-hidden="true">{preview}</span>
			{/if}
		{/if}
	</div>
{/if}

<style>
	/* The parts are placed by --pagination-start, -size and -at. */
	:global([data-component="pagination-track"]) {
		position: relative;
		height: 3px;
		margin-inline: 8px;
	}

	:global([data-pagination-rail]),
	:global([data-pagination-fill]) {
		position: absolute;
		top: 50%;
		height: 3px;
		translate: 0 -50%;
		border-radius: var(--radius-mark);
		pointer-events: none;
	}

	:global([data-pagination-rail]) {
		inset-inline: 0;
		background: color-mix(in srgb, var(--ink) 14%, transparent);
	}

	:global([data-pagination-fill]) {
		left: var(--pagination-start);
		width: var(--pagination-size);
		background: var(--accent);
		transition:
			left 200ms ease,
			width 200ms ease,
			top 200ms ease,
			height 200ms ease;
	}

	:global([data-component="pagination-track"][data-playhead]) {
		cursor: pointer;
		touch-action: none;
	}

	:global([data-component="pagination-track"][data-variant="line"][data-playhead]) {
		height: 20px;
	}

	:global(
		[data-component="pagination-track"][data-variant="line"][data-playhead][data-orientation="horizontal"]
			:is([data-pagination-rail], [data-pagination-fill])
	) {
		height: 4px;
	}

	:global([data-pagination-head]) {
		position: absolute;
		top: 50%;
		left: var(--pagination-at);
		width: 6px;
		height: 14px;
		translate: -50% -50%;
		border-radius: 3px;
		background: var(--ink);
		box-shadow: 0 0 0 2px var(--surface-page);
		pointer-events: none;
		transition:
			left 200ms ease,
			top 200ms ease,
			scale 150ms ease;
	}

	:global([data-component="pagination-track"][data-playhead]:hover [data-pagination-head]),
	:global([data-component="pagination-track"][data-dragging] [data-pagination-head]) {
		scale: 1.3;
	}

	/* An edge stays 3px in the layout, only its target is higher. */
	:global([data-component="pagination-track"][data-variant="edge"]) {
		width: 100%;
		margin: 0;
	}

	:global([data-component="pagination-track"][data-variant="edge"][data-playhead]::before) {
		position: absolute;
		inset: -9px 0;
		content: "";
	}

	/* On an edge the block is the handle. */
	:global([data-component="pagination-track"][data-variant="edge"] [data-pagination-head]) {
		display: none;
	}

	:global([data-component="pagination-track"][data-variant="edge"][data-playhead]:hover [data-pagination-fill]),
	:global([data-component="pagination-track"][data-variant="edge"][data-dragging] [data-pagination-fill]) {
		height: 7px;
	}

	:global([data-pagination-bubble]) {
		position: absolute;
		bottom: calc(100% + 4px);
		left: var(--pagination-at);
		translate: -50% 0;
		border: 1px solid var(--line-control);
		border-radius: var(--radius-control);
		background: var(--surface-raised);
		padding: 3px 8px;
		color: var(--ink);
		font: 0.75rem/1.2 var(--font-mono);
		white-space: nowrap;
		pointer-events: none;
	}

	:global([data-component="pagination-track"][data-dragging] [data-pagination-fill]),
	:global([data-component="pagination-track"][data-dragging] [data-pagination-head]) {
		transition-property: height, scale;
	}

	:global([data-component="pagination-track"][data-disabled]) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	/* Vertical: the first page is at the top, beside the list. */
	:global([data-component="pagination-track"][data-orientation="vertical"]) {
		width: 3px;
		height: auto;
		margin: 8px 0;
	}

	:global([data-component="pagination-track"][data-orientation="vertical"] [data-pagination-rail]) {
		inset: 0 auto 0 50%;
		width: 3px;
		height: auto;
		translate: -50% 0;
	}

	:global([data-component="pagination-track"][data-orientation="vertical"] [data-pagination-fill]) {
		top: var(--pagination-start);
		left: 50%;
		width: 3px;
		height: var(--pagination-size);
		translate: -50% 0;
	}

	:global([data-component="pagination-track"][data-orientation="vertical"][data-playhead]) {
		width: 20px;
		height: auto;
	}

	:global([data-component="pagination-track"][data-orientation="vertical"] [data-pagination-head]) {
		top: var(--pagination-at);
		left: 50%;
		width: 14px;
		height: 6px;
	}

	:global([data-component="pagination-track"][data-orientation="vertical"] [data-pagination-bubble]) {
		top: var(--pagination-at);
		bottom: auto;
		left: calc(100% + 4px);
		translate: 0 -50%;
	}

	@media (pointer: coarse) {
		:global([data-component="pagination-track"][data-variant="line"][data-playhead]:not([data-orientation="vertical"])) {
			height: 32px;
		}

		:global([data-component="pagination-track"][data-variant="edge"][data-playhead]::before) {
			inset: -16px 0;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-pagination-fill]),
		:global([data-pagination-head]) {
			transition: none;
		}
	}

	@media (forced-colors: active) {
		:global([data-pagination-rail]) {
			background: GrayText;
		}

		:global([data-pagination-fill]) {
			background: Highlight;
		}

		:global([data-pagination-head]) {
			background: CanvasText;
		}
	}
</style>
