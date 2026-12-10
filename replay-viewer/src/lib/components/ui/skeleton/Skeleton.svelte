<script lang="ts">
	import { sizeStyle } from "./helpers.ts";
	import type { SkeletonProps } from "./types.ts";

	let {
		variant = "block",
		width,
		height,
		class: className,
		child,
		ref = $bindable(null),
		...restProps
	}: SkeletonProps = $props();

	const attributes = $derived({
		...restProps,
		"aria-hidden": true,
		class: className,
		style: sizeStyle(variant, width, height),
		"data-component": "skeleton",
		"data-variant": variant
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes}></span>
{/if}

<style>
	/* `:where` keeps the default sizes weaker than a class of the consumer. */
	:global([data-component="skeleton"]) {
		display: block;
		flex: none;
		border-radius: var(--radius-control);
		background: color-mix(in srgb, var(--ink) 9%, transparent);
		animation: skeleton-pulse 1.6s ease-in-out infinite;
	}

	:global(:where([data-component="skeleton"][data-variant="block"])) {
		width: 100%;
		height: 4rem;
	}

	:global(:where([data-component="skeleton"][data-variant="text"])) {
		width: 100%;
		height: 0.75rem;
	}

	:global(:where([data-component="skeleton"][data-variant="circle"])) {
		width: 2rem;
		height: 2rem;
	}

	:global([data-component="skeleton"][data-variant="text"]) {
		border-radius: 4px;
	}

	:global([data-component="skeleton"][data-variant="circle"]) {
		border-radius: 50%;
	}

	@keyframes -global-skeleton-pulse {
		0%,
		100% {
			opacity: 1;
		}

		50% {
			opacity: 0.4;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-component="skeleton"]) {
			animation: none;
		}
	}

	@media (forced-colors: active) {
		:global([data-component="skeleton"]) {
			border: 1px solid GrayText;
		}
	}
</style>
