<script lang="ts">
	import X from "@lucide/svelte/icons/x";
	import { getComboboxContext } from "./combobox-context.svelte.ts";
	import type { ComboboxTokensProps } from "./types.ts";

	let { removeLabel = (label) => `Remove ${label}`, class: className, children }: ComboboxTokensProps = $props();

	const combobox = getComboboxContext("ComboboxTokens");

	const fixed = $derived(combobox.disabled || combobox.readonly);
</script>

{#each combobox.selection as token (token.value)}
	{#if children}
		{@render children({ ...token, remove: () => combobox.remove(token.value, "pointer") })}
	{:else}
		<span class={["token", className]} data-component="combobox-token" data-value={token.value}>
			<span>{token.label}</span>
			{#if !fixed}
				<!-- Not a tab stop: Backspace removes the last, the list any of them. -->
				<button
					type="button"
					tabindex="-1"
					aria-label={removeLabel(token.label)}
					onmousedown={(event) => event.preventDefault()}
					onclick={() => {
						combobox.remove(token.value, "pointer");
						combobox.input?.focus();
					}}
				>
					<X size={12} aria-hidden="true" />
				</button>
			{/if}
		</span>
	{/if}
{/each}

<style>
	.token {
		display: inline-flex;
		min-width: 0;
		min-height: 22px;
		align-items: center;
		gap: 2px;
		border-radius: var(--radius-control);
		background: var(--accent-subtle);
		padding: 0 2px 0 8px;
		color: var(--ink);
		font: 400 0.75rem/1.4 var(--font-mono);
		overflow-wrap: anywhere;
		cursor: default;
	}

	/* Without the button the words need room at their end. */
	.token > span:last-child {
		padding-inline-end: 6px;
	}

	button {
		display: inline-grid;
		width: 22px;
		height: 22px;
		flex: none;
		place-items: center;
		border: 0;
		border-radius: var(--radius-control);
		background: transparent;
		padding: 0;
		color: var(--ink-secondary);
	}

	button:hover {
		color: var(--ink);
	}

	@media (pointer: coarse) {
		.token {
			min-height: 32px;
		}

		button {
			width: 32px;
			height: 32px;
		}
	}

	@media (forced-colors: active) {
		.token {
			border: 1px solid CanvasText;
		}
	}
</style>
