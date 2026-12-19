<script lang="ts">
	import { setTooltipProviderContext } from "./tooltip-context.svelte.ts";
	import type { TooltipProviderProps } from "./types.ts";

	let {
		delayDuration = 700,
		skipDelayDuration = 300,
		disabled = false,
		disableHoverableContent = false,
		disableCloseOnTriggerClick = false,
		ignoreNonKeyboardFocus = false,
		children
	}: TooltipProviderProps = $props();

	// Not state: only event handlers ask.
	let openOne: (() => void) | undefined;
	let closedAt = -Infinity;

	setTooltipProviderContext({
		get options() {
			return {
				delayDuration,
				disabled,
				disableHoverableContent,
				disableCloseOnTriggerClick,
				ignoreNonKeyboardFocus
			};
		},
		skipping: () => skipDelayDuration > 0 && (openOne !== undefined || performance.now() - closedAt < skipDelayDuration),
		activate(close) {
			if (openOne && openOne !== close) openOne();
			openOne = close;
		},
		deactivate(close) {
			if (openOne !== close) return;
			openOne = undefined;
			closedAt = performance.now();
		}
	});
</script>

{@render children?.()}
