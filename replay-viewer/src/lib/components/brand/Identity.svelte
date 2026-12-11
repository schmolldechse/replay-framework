<script module lang="ts">
	import type { ClassValue, HTMLAnchorAttributes } from "svelte/elements";

	export type IdentityLayout = "auto" | "path" | "stack";
	export type IdentitySize = "default" | "large";

	export interface IdentityProps extends Omit<HTMLAnchorAttributes, "children" | "class"> {
		/** The part of the viewer one is in, such as "Diagnostics". Without it only the wordmark stands. */
		area?: string;
		/** `path` is one line, `stack` is two. `auto` stacks on narrow screens. */
		layout?: IdentityLayout;
		/** `large` is for pages that have nothing else to show first, such as the start page. */
		size?: IdentitySize;
		class?: ClassValue;
		ref?: HTMLAnchorElement | null;
	}
</script>

<script lang="ts">
	let {
		area,
		layout = "auto",
		size = "default",
		href = "/",
		class: className,
		ref = $bindable(null),
		"aria-label": label,
		...restProps
	}: IdentityProps = $props();
</script>

<a
	{...restProps}
	bind:this={ref}
	{href}
	class={className}
	aria-label={label ?? (area ? `Replay ${area}, start` : "Replay, start")}
	data-component="identity"
	data-layout={layout}
	data-size={size}
	data-area={area ? "" : undefined}
>
	<!-- The mark: an R whose stem breaks for a rewind chevron. -->
	<svg data-identity-mark viewBox="0 0 100 128" aria-hidden="true">
		<path d="M14 10V38M14 90V118M32 10H54C74 10 88 22 88 38C88 54 74 66 54 66H48M58 82L88 118" />
		<path data-identity-chevron d="M40 40L14 64L40 88" />
	</svg>
	<span data-identity-words>
		<span data-identity-brand>Replay</span>
		{#if area}
			<span data-identity-slash aria-hidden="true"></span>
			<span data-identity-area>{area}</span>
		{/if}
	</span>
</a>

<style>
	/* Path is the base; stack only rearranges the same elements. */
	:global([data-component="identity"]) {
		display: inline-flex;
		min-width: 0;
		max-width: 100%;
		align-items: center;
		gap: 10px;
		border-radius: var(--radius-control);
		color: var(--ink);
		font-family: var(--font-display);
		font-size: 1.0625rem;
		line-height: 1.2;
		text-decoration: none;
	}

	:global([data-component="identity"]:hover) {
		color: var(--ink);
	}

	[data-identity-mark] {
		width: 1.25rem;
		height: 1.6rem;
		flex: none;
		fill: none;
		stroke: var(--ink);
		stroke-width: 12;
		stroke-linecap: round;
		stroke-linejoin: round;
	}

	[data-identity-chevron] {
		stroke: var(--accent);
		transition: translate 180ms ease;
	}

	/* The chevron rewinds a little. */
	@media (hover: hover) {
		:global([data-component="identity"]:hover) [data-identity-chevron] {
			translate: -7px 0;
		}
	}

	:global([data-component="identity"]:focus-visible) [data-identity-chevron] {
		translate: -7px 0;
	}

	[data-identity-words] {
		display: flex;
		min-width: 0;
		align-items: center;
		gap: 0.7em;
		white-space: nowrap;
	}

	[data-identity-brand] {
		font-weight: 600;
	}

	[data-identity-slash] {
		width: 1.5px;
		height: 1.2em;
		flex: none;
		background: var(--line-control);
		rotate: 18deg;
	}

	/* The padding keeps descenders from being cut off with the overflow. */
	[data-identity-area] {
		overflow: hidden;
		margin-block-end: -0.2em;
		padding-block-end: 0.2em;
		color: var(--accent);
		font-weight: 500;
		text-overflow: ellipsis;
	}

	:global([data-component="identity"][data-layout="stack"]) [data-identity-words] {
		display: grid;
		grid-template-columns: minmax(0, 1fr);
		gap: 0.125em;
		line-height: 1.05;
	}

	:global([data-component="identity"][data-layout="stack"]) [data-identity-slash] {
		display: none;
	}

	:global([data-component="identity"][data-layout="stack"][data-area]) [data-identity-brand] {
		color: var(--ink-muted);
		font-size: 0.7em;
		font-weight: 500;
		line-height: 1;
	}

	:global([data-component="identity"][data-layout="stack"]) [data-identity-area] {
		color: var(--ink);
		font-weight: 600;
	}

	/* Beside two lines the mark reaches from the cap height of the wordmark to the
	   baseline of the area. The margin makes up for where the lines sit in their boxes. */
	:global([data-component="identity"][data-layout="stack"][data-area]) [data-identity-mark] {
		width: 1.367em;
		height: 1.75em;
		margin-block-end: 0.106em;
	}

	@media (max-width: 40rem) {
		:global([data-component="identity"][data-layout="auto"]) [data-identity-words] {
			display: grid;
			grid-template-columns: minmax(0, 1fr);
			gap: 0.125em;
			line-height: 1.05;
		}

		:global([data-component="identity"][data-layout="auto"]) [data-identity-slash] {
			display: none;
		}

		:global([data-component="identity"][data-layout="auto"][data-area]) [data-identity-brand] {
			color: var(--ink-muted);
			font-size: 0.7em;
			font-weight: 500;
			line-height: 1;
		}

		:global([data-component="identity"][data-layout="auto"]) [data-identity-area] {
			color: var(--ink);
			font-weight: 600;
		}

		:global([data-component="identity"][data-layout="auto"][data-area]) [data-identity-mark] {
			width: 1.367em;
			height: 1.75em;
			margin-block-end: 0.106em;
		}
	}

	:global([data-component="identity"][data-size="large"]) {
		gap: 16px;
		font-size: 2.25rem;
	}

	:global([data-component="identity"][data-size="large"]) [data-identity-mark] {
		width: 2.15rem;
		height: 2.75rem;
	}

	@media (prefers-reduced-motion: reduce) {
		[data-identity-chevron] {
			transition: none;
		}

		:global([data-component="identity"]:hover) [data-identity-chevron],
		:global([data-component="identity"]:focus-visible) [data-identity-chevron] {
			translate: none;
		}
	}

	@media (forced-colors: active) {
		[data-identity-mark],
		[data-identity-chevron] {
			stroke: LinkText;
		}

		[data-identity-slash] {
			background: CanvasText;
		}
	}
</style>
