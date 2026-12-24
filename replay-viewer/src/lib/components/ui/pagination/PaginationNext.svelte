<script lang="ts">
	import ChevronRight from "@lucide/svelte/icons/chevron-right";
	import type { HTMLAnchorAttributes, HTMLButtonAttributes } from "svelte/elements";
	import { getPaginationContext } from "./pagination-context.svelte.ts";
	import type { PaginationStepProps } from "./types.ts";

	let {
		label,
		class: className,
		child,
		ref = $bindable(null),
		onclick,
		"aria-label": ariaLabel = "Next page",
		...restProps
	}: PaginationStepProps = $props();

	const pagination = getPaginationContext("PaginationNext");

	const target = $derived(pagination.page + 1);
	const unavailable = $derived(pagination.disabled || target > pagination.pageCount);
	const href = $derived(pagination.href(Math.max(Math.min(target, pagination.pageCount), 1)));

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
		"data-component": "pagination-next",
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
			{#if label}{@render label()}{:else}<ChevronRight aria-hidden="true" />{/if}
		</button>
	{:else}
		<a bind:this={ref} {...attributes as HTMLAnchorAttributes}>
			{#if label}{@render label()}{:else}<ChevronRight aria-hidden="true" />{/if}
		</a>
	{/if}
</li>

<style>
	:global([data-component="pagination-next"][data-orientation="vertical"] svg) {
		rotate: 90deg;
	}
</style>
