<script lang="ts">
	import { getPaginationContext } from "./pagination-context.svelte.ts";
	import type { PaginationEllipsisProps } from "./types.ts";

	let {
		label = "More pages",
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: PaginationEllipsisProps = $props();

	getPaginationContext("PaginationEllipsis");

	const attributes = $derived({
		...restProps,
		class: className,
		"data-component": "pagination-ellipsis",
		"data-pagination-slot": ""
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<li bind:this={ref} {...attributes}>
		<span aria-hidden="true">
			{#if children}{@render children()}{:else}…{/if}
		</span>
		<span class="spoken">{label}</span>
	</li>
{/if}

<style>
	:global([data-component="pagination-ellipsis"]) {
		min-width: 36px;
		height: 36px;
		align-items: center;
		color: var(--ink-muted);
		font-size: 0.875rem;
		user-select: none;
	}

	@media (pointer: coarse) {
		:global([data-component="pagination-ellipsis"]) {
			min-width: 44px;
			height: 44px;
		}
	}

	.spoken {
		position: absolute;
		width: 1px;
		height: 1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
	}
</style>
