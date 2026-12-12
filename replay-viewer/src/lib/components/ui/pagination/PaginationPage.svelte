<script lang="ts">
	import type { HTMLAnchorAttributes, HTMLButtonAttributes } from "svelte/elements";
	import { getPaginationContext } from "./pagination-context.svelte.ts";
	import type { PaginationPageProps } from "./types.ts";

	let {
		page,
		class: className,
		children,
		child,
		ref = $bindable(null),
		onclick,
		"aria-label": ariaLabel,
		...restProps
	}: PaginationPageProps = $props();

	const pagination = getPaginationContext("PaginationPage");

	const selected = $derived(page.value === pagination.page);
	const href = $derived(pagination.href(page.value));

	function click(event: MouseEvent) {
		onclick?.(event);
		if (!event.defaultPrevented) pagination.select(page.value, event);
	}

	const attributes = $derived({
		...restProps,
		class: className,
		"aria-label": ariaLabel ?? `Page ${page.value}`,
		"aria-current": selected ? ("page" as const) : undefined,
		"data-component": "pagination-page",
		"data-pagination-trigger": "",
		"data-state": pagination.disabled ? "disabled" : selected ? "current" : "available",
		"data-selected": selected ? "" : undefined,
		onclick: click,
		...(href === undefined
			? { type: "button", disabled: pagination.disabled }
			: {
					href: pagination.disabled ? undefined : href,
					role: pagination.disabled ? "link" : undefined,
					"aria-disabled": pagination.disabled ? true : undefined
				})
	});
</script>

<li data-pagination-slot>
	{#if child}
		{@render child({ selected, props: attributes })}
	{:else if href === undefined}
		<button bind:this={ref} {...attributes as HTMLButtonAttributes}>
			{#if children}{@render children({ selected })}{:else}{page.value}{/if}
		</button>
	{:else}
		<a bind:this={ref} {...attributes as HTMLAnchorAttributes}>
			{#if children}{@render children({ selected })}{:else}{page.value}{/if}
		</a>
	{/if}
</li>
