<script lang="ts">
	import Bell from "@lucide/svelte/icons/bell";
	import CircleCheck from "@lucide/svelte/icons/circle-check";
	import CircleX from "@lucide/svelte/icons/circle-x";
	import Info from "@lucide/svelte/icons/info";
	import LoaderCircle from "@lucide/svelte/icons/loader-circle";
	import TriangleAlert from "@lucide/svelte/icons/triangle-alert";
	import { getToastItemContext } from "./toast-context.svelte.ts";
	import type { ToastContentProps } from "./types.ts";

	let { icon = true, children, child, class: className, ref = $bindable(null), ...restProps }: ToastContentProps = $props();

	const item = getToastItemContext("ToastContent");

	const ICONS = {
		neutral: Bell,
		info: Info,
		success: CircleCheck,
		warning: TriangleAlert,
		error: CircleX,
		loading: LoaderCircle
	};
	const Icon = $derived(ICONS[item.toast.variant]);

	const attributes = $derived({ ...restProps, class: className, "data-component": "toast-content" });
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes}>
		{#if icon}
			<span data-toast-icon><Icon aria-hidden="true" /></span>
		{/if}
		{@render children?.()}
	</div>
{/if}

<style>
	:global([data-component="toast-content"]) {
		display: grid;
		grid-template-columns: auto minmax(0, 1fr) auto auto;
		align-content: start;
		align-items: start;
		padding: 12px 10px 14px 14px;
	}

	:global([data-component="toast-content"] > [data-toast-icon]) {
		display: flex;
		grid-column: 1;
		grid-row: 1;
		margin-block-start: 1px;
		margin-inline-end: 10px;
		color: var(--toast-tone-text);
	}

	:global([data-component="toast-content"] > [data-toast-icon] svg) {
		width: 18px;
		height: 18px;
	}

	:global([data-component="toast"][data-variant="loading"] [data-toast-icon] svg) {
		animation: toast-spin 1s linear infinite;
	}

	@keyframes -global-toast-spin {
		to {
			rotate: 1turn;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		:global([data-component="toast"][data-variant="loading"] [data-toast-icon] svg) {
			animation: none;
		}
	}
</style>
