<script lang="ts" module>
	export type ButtonVariant = "primary" | "secondary" | "critical" | "text";
	export type ButtonSize = "small" | "default" | "large" | "icon";
</script>

<script lang="ts">
	import type { Snippet } from "svelte";
	import type { ClassValue, HTMLAnchorAttributes, HTMLButtonAttributes } from "svelte/elements";

	interface ChildState {
		/** Everything the rendered element needs: spread it onto it. */
		props: Record<string, unknown>;
		loading: boolean;
		loadingLabel: string;
		disabled: boolean;
	}

	interface SharedProps {
		variant?: ButtonVariant;
		disabled?: boolean;
		loading?: boolean;
		loadingLabel?: string;
		class?: ClassValue;
		children?: Snippet;
		child?: Snippet<[ChildState]>;
		ref?: HTMLButtonElement | HTMLAnchorElement | null;
	}

	/** An icon alone says nothing to a screen reader, so it needs a name. */
	type SizeProps = { size?: Exclude<ButtonSize, "icon"> } | { size: "icon"; "aria-label": string };

	type Owned = "children" | "class" | "disabled";
	type ElementProps =
		| (Omit<HTMLButtonAttributes, Owned> & { href?: undefined })
		| (Omit<HTMLAnchorAttributes, Owned | "href" | "type"> & { href: string; type?: never });

	type ButtonProps = SharedProps & SizeProps & ElementProps;

	let {
		variant = "secondary",
		size = "default",
		href,
		type = "button",
		disabled = false,
		loading = false,
		loadingLabel = "Loading",
		class: className,
		children,
		child,
		ref = $bindable(null),
		onclick,
		...restProps
	}: ButtonProps = $props();

	const inactive = $derived(disabled || loading);

	// A loading button stays focusable, so it is not `disabled`: it swallows the
	// click instead, which also stops the form submission a click would start.
	function click(event: MouseEvent) {
		if (inactive) {
			event.preventDefault();
			event.stopImmediatePropagation();
			return;
		}
		(onclick as ((event: MouseEvent) => void) | undefined)?.(event);
	}

	const shared = $derived({
		...restProps,
		class: className,
		"aria-busy": loading ? true : undefined,
		"aria-disabled": inactive ? true : undefined,
		"data-component": "button",
		"data-variant": variant,
		"data-size": size,
		"data-state": loading ? "loading" : disabled ? "disabled" : "idle",
		"data-disabled": disabled ? "" : undefined,
		onclick: click
	});

	// A link that must not be followed has no address.
	const elementProps = $derived(
		href === undefined
			? { ...shared, type, disabled, "data-element": "button" }
			: {
					...shared,
					href: inactive ? undefined : href,
					role: inactive ? "link" : restProps.role,
					tabindex: disabled ? -1 : loading ? 0 : restProps.tabindex,
					"data-element": "anchor"
				}
	);
</script>

{#snippet content()}
	{#if loading}
		{#if size === "icon"}
			<span class="hidden-label">{loadingLabel}</span>
		{:else}
			{loadingLabel}
		{/if}
	{:else}
		{@render children?.()}
	{/if}
{/snippet}

{#if child}
	{@render child({ props: elementProps, loading, loadingLabel, disabled })}
{:else if href === undefined}
	<button bind:this={ref} {...elementProps as HTMLButtonAttributes}>{@render content()}</button>
{:else}
	<a bind:this={ref} {...elementProps as HTMLAnchorAttributes}>{@render content()}</a>
{/if}

<style>
	/* The rules are global and keyed by data-component so that they also reach an
	   element rendered through `child`. The key is drawn by ::before: pressing it
	   moves the face down without moving anything around the button. */
	:global([data-component="button"]) {
		--button-face: var(--surface-raised);
		--button-edge: var(--line-control);
		position: relative;
		isolation: isolate;
		display: inline-flex;
		min-width: 0;
		min-height: 36px;
		align-items: center;
		justify-content: center;
		gap: 6px;
		border: 0;
		border-radius: var(--radius-control);
		background: transparent;
		padding: 2px 14px 4px;
		color: var(--ink);
		font: 600 0.875rem/1.2 var(--font-sans);
		text-align: center;
		text-decoration: none;
		cursor: pointer;
		user-select: none;
	}

	:global([data-component="button"]::before) {
		position: absolute;
		z-index: -1;
		inset: 0;
		border: 1px solid var(--button-edge);
		border-bottom-width: 3px;
		border-radius: inherit;
		background: var(--button-face);
		content: "";
		transition:
			background-color 150ms ease,
			border-color 150ms ease;
	}

	:global([data-component="button"][data-variant="primary"]) {
		--button-face: var(--accent);
		--button-edge: var(--accent-edge);
		color: var(--ink-on-accent);
	}

	:global([data-component="button"][data-variant="critical"]) {
		--button-edge: var(--failure);
		color: var(--failure-text);
	}

	:global([data-component="button"][data-variant="text"]) {
		--button-face: transparent;
		--button-edge: transparent;
		color: var(--accent);
	}

	:global([data-component="button"][data-state="idle"]:hover) {
		--button-face: color-mix(in srgb, var(--ink) 5%, var(--surface-raised));
		--button-edge: var(--ink-secondary);
	}

	:global([data-component="button"][data-variant="primary"][data-state="idle"]:hover) {
		--button-face: var(--accent-hover);
		--button-edge: color-mix(in srgb, var(--ink) 20%, var(--accent-edge));
		color: var(--ink-on-accent);
	}

	:global([data-component="button"][data-variant="critical"][data-state="idle"]:hover) {
		--button-edge: var(--failure-text);
		color: var(--failure-text);
	}

	:global([data-component="button"][data-variant="text"][data-state="idle"]:hover) {
		--button-face: var(--surface-hover);
		--button-edge: var(--line);
		color: var(--accent-hover);
	}

	/* Pressed: the face drops by 2px onto its edge. */
	:global([data-component="button"][data-state="idle"]:active) {
		padding-top: 4px;
		padding-bottom: 2px;
	}

	:global([data-component="button"][data-state="idle"]:active::before) {
		top: 2px;
		border-bottom-width: 1px;
	}

	:global([data-component="button"][data-size="small"]) {
		min-height: 28px;
		gap: 4px;
		padding-inline: 10px;
		font-size: 0.8125rem;
	}

	:global([data-component="button"][data-size="large"]) {
		min-height: 44px;
		padding-inline: 18px;
		font-size: 0.9375rem;
	}

	:global([data-component="button"][data-size="icon"]) {
		width: 36px;
		padding-inline: 0;
	}

	:global([data-component="button"] svg) {
		flex: none;
		width: 16px;
		height: 16px;
	}

	:global([data-component="button"][data-size="icon"] svg) {
		width: 18px;
		height: 18px;
	}

	:global([data-component="button"][data-state="disabled"]) {
		opacity: 0.45;
		cursor: not-allowed;
	}

	/* Loading: three ticks in front of the label light up one after another.
	   One bar and two shadows of it, so that a `child` element gets them too. */
	:global([data-component="button"][data-state="loading"]) {
		cursor: progress;
	}

	:global([data-component="button"][data-state="loading"]::after) {
		--tick-dim: color-mix(in srgb, currentColor 25%, transparent);
		order: -1;
		width: 3px;
		height: 12px;
		margin-right: 10px;
		background: currentColor;
		box-shadow:
			5px 0 0 var(--tick-dim),
			10px 0 0 var(--tick-dim);
		content: "";
		animation: button-ticks 0.9s steps(1, end) infinite;
	}

	@keyframes -global-button-ticks {
		0%,
		100% {
			background: currentColor;
			box-shadow:
				5px 0 0 var(--tick-dim),
				10px 0 0 var(--tick-dim);
		}
		33% {
			background: var(--tick-dim);
			box-shadow:
				5px 0 0 currentColor,
				10px 0 0 var(--tick-dim);
		}
		66% {
			background: var(--tick-dim);
			box-shadow:
				5px 0 0 var(--tick-dim),
				10px 0 0 currentColor;
		}
	}

	@media (pointer: coarse) {
		:global([data-component="button"]) {
			min-height: 44px;
		}

		:global([data-component="button"][data-size="icon"]) {
			width: 44px;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-component="button"][data-state="loading"]::after) {
			animation: none;
		}
	}

	.hidden-label {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}
</style>
