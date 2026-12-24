<script module lang="ts">
	import type { Snippet } from "svelte";
	import type { ClassValue, HTMLAttributes } from "svelte/elements";

	export type BadgeVariant = "neutral" | "info" | "success" | "warning" | "serious" | "critical";
	export type BadgeSize = "default" | "compact";

	export interface BadgeProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children" | "class"> {
		variant?: BadgeVariant;
		size?: BadgeSize;
		/** Replaces the variant's icon, or gives `neutral` one. */
		icon?: Snippet;
		class?: ClassValue;
		children?: Snippet;
		/** Renders your own element: spread `props` onto it and add the content. */
		child?: Snippet<[{ props: Record<string, unknown> }]>;
		ref?: HTMLSpanElement | null;
	}
</script>

<script lang="ts">
	import Check from "@lucide/svelte/icons/check";
	import CircleAlert from "@lucide/svelte/icons/circle-alert";
	import Info from "@lucide/svelte/icons/info";
	import ShieldAlert from "@lucide/svelte/icons/shield-alert";
	import TriangleAlert from "@lucide/svelte/icons/triangle-alert";

	let {
		variant = "neutral",
		size = "default",
		icon,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: BadgeProps = $props();

	// Every status has a shape of its own, so color is never the only signal.
	const icons = {
		neutral: undefined,
		info: Info,
		success: Check,
		warning: TriangleAlert,
		serious: ShieldAlert,
		critical: CircleAlert
	};
	const VariantIcon = $derived(icons[variant]);

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "badge",
		"data-variant": variant,
		"data-size": size
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<span bind:this={ref} {...attributes}>
		{#if icon}
			<span data-badge-icon aria-hidden="true">{@render icon()}</span>
		{:else if VariantIcon}
			<span data-badge-icon aria-hidden="true"><VariantIcon size={12} strokeWidth={2.5} /></span>
		{/if}
		<span>{@render children?.()}</span>
	</span>
{/if}

<style>
	:global([data-component="badge"]) {
		--badge-ink: var(--ink-secondary);
		display: inline-flex;
		max-width: 100%;
		min-height: 22px;
		align-items: center;
		gap: 4px;
		border-radius: var(--radius-control);
		background: color-mix(in srgb, var(--badge-ink) 13%, transparent);
		padding: 2px 8px;
		color: var(--badge-ink);
		font: 600 0.75rem/1.33 var(--font-sans);
		overflow-wrap: anywhere;
	}

	:global([data-component="badge"][data-size="compact"]) {
		min-height: 18px;
		padding: 1px 6px;
		line-height: 1.2;
	}

	:global([data-component="badge"][data-variant="success"]) {
		--badge-ink: var(--healthy-text);
	}

	:global([data-component="badge"][data-variant="warning"]) {
		--badge-ink: var(--warning);
	}

	:global([data-component="badge"][data-variant="serious"]) {
		--badge-ink: var(--stall);
	}

	:global([data-component="badge"][data-variant="critical"]) {
		--badge-ink: var(--failure-text);
	}

	:global([data-badge-icon]) {
		display: inline-flex;
		flex: none;
	}

	@media (forced-colors: active) {
		:global([data-component="badge"]) {
			border: 1px solid CanvasText;
		}
	}
</style>
