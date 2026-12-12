<script lang="ts">
	// An action of the header: a button with icon and words, the icon alone on
	// narrow screens.
	import Button from "../ui/Button.svelte";
	import type { ShellActionProps } from "./types.ts";

	let { label, icon: Icon, href, ...restProps }: ShellActionProps = $props();
</script>

{#snippet content()}
	<Icon aria-hidden="true" />
	<span data-shell-action-label>{label}</span>
{/snippet}

{#if href === undefined}
	<Button {...restProps} data-shell-action aria-label={label}>{@render content()}</Button>
{:else}
	<Button {...restProps} {href} data-shell-action aria-label={label}>{@render content()}</Button>
{/if}

<style>
	@media (max-width: 40rem) {
		:global([data-component="button"][data-shell-action]) {
			min-width: 36px;
			padding-inline: 9px;
		}

		[data-shell-action-label] {
			display: none;
		}
	}

	@media (max-width: 40rem) and (pointer: coarse) {
		:global([data-component="button"][data-shell-action]) {
			min-width: 44px;
		}
	}
</style>
