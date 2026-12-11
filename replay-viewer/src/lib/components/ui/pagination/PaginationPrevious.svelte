<script lang="ts">
	import ChevronLeft from "@lucide/svelte/icons/chevron-left";
	import type { HTMLAnchorAttributes, HTMLButtonAttributes } from "svelte/elements";
	import { getPaginationContext } from "./pagination-context.svelte.ts";
	import type { PaginationStepProps } from "./types.ts";

	let {
		label,
		class: className,
		child,
		ref = $bindable(null),
		onclick,
		"aria-label": ariaLabel = "Previous page",
		...restProps
	}: PaginationStepProps = $props();

	const pagination = getPaginationContext("PaginationPrevious");

	const target = $derived(pagination.page - 1);
	const unavailable = $derived(pagination.disabled || target < 1);
	const href = $derived(pagination.href(Math.max(target, 1)));

	function click(event: MouseEvent) {
		if (unavailable) return event.preventDefault();
		onclick?.(event);
		if (!event.defaultPrevented) pagination.select(target, event);
	}

	// At the end of the pages it is only marked as disabled, so that it keeps the
	// focus of someone who has just paged there.
	const attributes = $derived({
		...restProps,
		class: className,
		"aria-label": ariaLabel,
		"aria-disabled": unavailable ? true : undefined,
		"data-component": "pagination-previous",
		"data-pagination-trigger": "",
		"data-orientation": pagination.orientation,
		"data-state": unavailable ? "disabled" : "available",
		onclick: click,
		...(href === undefined
			? { type: "button", disabled: pagination.disabled }
			: { href: unavailable ? undefined : href, role: "link", tabindex: pagination.disabled ? -1 : 0 })
	});
</script>

<li>
	{#if child}
		{@render child({ disabled: unavailable, props: attributes })}
	{:else if href === undefined}
		<button bind:this={ref} {...attributes as HTMLButtonAttributes}>
			{#if label}{@render label()}{:else}<ChevronLeft aria-hidden="true" />{/if}
		</button>
	{:else}
		<a bind:this={ref} {...attributes as HTMLAnchorAttributes}>
			{#if label}{@render label()}{:else}<ChevronLeft aria-hidden="true" />{/if}
		</a>
	{/if}
</li>

<style>
	:global([data-component="pagination-previous"][data-orientation="vertical"] svg) {
		rotate: 90deg;
	}
</style>
