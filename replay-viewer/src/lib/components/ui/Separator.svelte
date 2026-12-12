<script module lang="ts">
	import type { Snippet } from "svelte";
	import type { ClassValue, HTMLAttributes } from "svelte/elements";

	export type SeparatorOrientation = "horizontal" | "vertical";

	export interface SeparatorProps extends Omit<
		HTMLAttributes<HTMLDivElement>,
		"children" | "class" | "role" | "aria-hidden" | "aria-orientation"
	> {
		orientation?: SeparatorOrientation;
		/** A decorative line is hidden from assistive technology. */
		decorative?: boolean;
		class?: ClassValue;
		/** Renders your own element: spread `props` onto it. */
		child?: Snippet<[{ props: Record<string, unknown> }]>;
		ref?: HTMLDivElement | null;
	}
</script>

<script lang="ts">
	let {
		orientation = "horizontal",
		decorative = true,
		class: className,
		child,
		ref = $bindable(null),
		...restProps
	}: SeparatorProps = $props();

	const attributes = $derived({
		...restProps,
		role: decorative ? ("none" as const) : ("separator" as const),
		"aria-hidden": decorative ? true : undefined,
		"aria-orientation": !decorative && orientation === "vertical" ? ("vertical" as const) : undefined,
		class: className,
		"data-component": "separator",
		"data-orientation": orientation
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}></div>
{/if}

<style>
	/* Drawn as a border, so that high contrast modes keep it. */
	:global([data-component="separator"]) {
		flex: none;
		margin: 0;
		border: 0;
	}

	:global([data-component="separator"][data-orientation="horizontal"]) {
		width: 100%;
		border-top: 1px solid var(--line);
	}

	/* As high as the row it stands in, and one line of text on its own. */
	:global([data-component="separator"][data-orientation="vertical"]) {
		display: inline-block;
		min-height: 1em;
		align-self: stretch;
		border-left: 1px solid var(--line);
		vertical-align: middle;
	}
</style>
