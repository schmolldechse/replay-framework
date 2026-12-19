<script lang="ts">
	import Identity from "../brand/Identity.svelte";
	import TooltipProvider from "../ui/tooltip/TooltipProvider.svelte";
	import type { AppShellProps } from "./types.ts";

	let {
		area,
		views = [],
		width = "default",
		context,
		actions,
		class: className,
		children,
		ref = $bindable(null),
		...restProps
	}: AppShellProps = $props();

	let main = $state<HTMLElement | null>(null);
</script>

<TooltipProvider>
	<div
		{...restProps}
		bind:this={ref}
		class={className}
		data-component="app-shell"
		data-width={width}
		data-views={views.length > 0 ? "" : undefined}
	>
		<!-- A button, not a link to a fragment: the fragment of a report holds its key. -->
		<button type="button" data-shell-skip onclick={() => main?.focus()}>Skip to content</button>

		<header data-shell-header>
			<Identity {area} />
			{#if context}
				<div data-shell-context>{@render context()}</div>
			{/if}
			{#if actions}
				<div data-shell-actions>{@render actions()}</div>
			{/if}
		</header>

		{#if views.length > 0}
			<nav data-shell-views aria-label="Views">
				{#each views as view (view.href)}
					<a href={view.href} aria-current={view.current ? "page" : undefined}>
						<view.icon size={18} aria-hidden="true" />
						<span>{view.label}</span>
					</a>
				{/each}
			</nav>
		{/if}

		<main bind:this={main} tabindex="-1" data-shell-main>{@render children?.()}</main>
	</div>
</TooltipProvider>

<style>
	:global([data-component="app-shell"]) {
		min-width: 0;
	}

	[data-shell-skip] {
		position: absolute;
		z-index: 30;
		top: 8px;
		left: 8px;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}

	[data-shell-skip]:focus-visible {
		width: auto;
		height: auto;
		clip-path: none;
		border: 1px solid var(--line-control);
		border-radius: var(--radius-control);
		background: var(--surface-raised);
		padding: 8px 14px;
		color: var(--ink);
		font: 600 0.875rem var(--font-sans);
	}

	[data-shell-header] {
		display: flex;
		min-height: 56px;
		align-items: center;
		gap: 10px;
		border-bottom: 1px solid var(--line);
		background: var(--surface-raised);
		padding: 0 16px;
	}

	[data-shell-context] {
		display: flex;
		min-width: 0;
		align-items: center;
		gap: 10px;
		margin-left: auto;
	}

	/* Without context the actions take its place at the end. */
	[data-shell-header] > :global([data-component="identity"] + [data-shell-actions]) {
		margin-left: auto;
	}

	/* Where it gets tight, what is open gives way, never the identity. */
	[data-shell-header] > :global([data-component="identity"]) {
		flex: none;
		margin-right: 14px;
	}

	[data-shell-actions] {
		display: flex;
		flex: none;
		align-items: center;
		gap: 8px;
	}

	/* Where there are no views, the header is what stays. */
	:global([data-component="app-shell"]:not([data-views])) [data-shell-header] {
		position: sticky;
		z-index: 10;
		top: 0;
	}

	[data-shell-views] {
		position: sticky;
		z-index: 10;
		top: 0;
		display: flex;
		border-bottom: 1px solid var(--line);
		background: var(--surface-page);
		padding: 0 4px;
	}

	[data-shell-views] a {
		position: relative;
		display: inline-flex;
		min-height: 44px;
		align-items: center;
		justify-content: center;
		gap: 7px;
		padding: 0 12px;
		color: var(--ink-secondary);
		font: 600 0.875rem/1.2 var(--font-sans);
		text-decoration: none;
		white-space: nowrap;
		transition: color 150ms ease;
	}

	[data-shell-views] a:hover,
	[data-shell-views] a[aria-current="page"] {
		color: var(--ink);
	}

	[data-shell-views] a:focus-visible {
		outline-offset: -3px;
	}

	[data-shell-views] a::after {
		position: absolute;
		right: 8px;
		bottom: -1px;
		left: 8px;
		height: 3px;
		border-radius: 2px;
		content: "";
	}

	[data-shell-views] a:hover::after {
		background: var(--line-control);
	}

	[data-shell-views] a[aria-current="page"]::after {
		background: var(--accent);
	}

	[data-shell-main] {
		box-sizing: border-box;
		max-width: 80rem;
		margin: 0 auto;
		padding: 16px 16px 48px;
	}

	/* It takes the focus only to be skipped to. */
	[data-shell-main]:focus {
		outline: none;
	}

	:global([data-component="app-shell"][data-width="wide"]) [data-shell-main] {
		max-width: 105rem;
	}

	@media (min-width: 40rem) {
		[data-shell-header] {
			padding: 0 24px;
		}

		[data-shell-views] {
			padding: 0 12px;
		}

		[data-shell-main] {
			padding: 24px 24px 64px;
		}
	}

	@media (max-width: 40rem) {
		[data-shell-header] {
			gap: 8px;
			padding: 0 12px;
		}

		[data-shell-header] > :global([data-component="identity"]) {
			margin-right: 0;
		}

		/* The views share the width, each icon above its word. */
		[data-shell-views] {
			display: grid;
			grid-auto-columns: minmax(0, 1fr);
			grid-auto-flow: column;
			padding: 0;
		}

		[data-shell-views] a {
			min-height: 56px;
			flex-direction: column;
			gap: 4px;
			padding: 0;
			font-size: 0.6875rem;
		}

		/* With views the status shrinks to its icon and the file to its value. */
		:global([data-component="app-shell"][data-views] [data-shell-file-kind]),
		:global([data-component="app-shell"][data-views] [data-shell-status-label]) {
			position: absolute;
			width: 1px;
			height: 1px;
			overflow: hidden;
			clip-path: inset(50%);
			white-space: nowrap;
		}

		:global([data-component="app-shell"][data-views] [data-component="badge"] > span:has(> [data-shell-status-label])) {
			position: absolute;
		}

		/* Without views there is a line of its own for what is open. */
		:global([data-component="app-shell"]:not([data-views])) [data-shell-header] {
			display: grid;
			grid-template-areas:
				"identity actions"
				"context context";
			grid-template-columns: minmax(0, 1fr) auto;
			grid-template-rows: minmax(56px, auto) auto;
			row-gap: 0;
		}

		:global([data-component="app-shell"]:not([data-views])) [data-shell-header] > :global([data-component="identity"]) {
			grid-area: identity;
			justify-self: start;
		}

		:global([data-component="app-shell"]:not([data-views])) [data-shell-actions] {
			grid-area: actions;
		}

		:global([data-component="app-shell"]:not([data-views])) [data-shell-context] {
			grid-area: context;
			justify-content: space-between;
			margin: 0 -12px;
			border-top: 1px solid var(--line);
			min-height: 40px;
			padding: 0 12px;
		}
	}

	/* On the narrowest screens the file is left with its copy mark. */
	@media (max-width: 22.4375rem) {
		:global([data-component="app-shell"][data-views] [data-shell-file-value]) {
			position: absolute;
			width: 1px;
			height: 1px;
			overflow: hidden;
			clip-path: inset(50%);
		}
	}

	@media (forced-colors: active) {
		[data-shell-views] a[aria-current="page"]::after {
			background: Highlight;
		}
	}
</style>
