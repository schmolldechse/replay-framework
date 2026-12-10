<!-- The frame of one field: its name, the marks of what happened to it, the way
     back and what is wrong with it. The input itself comes from the caller. -->
<script lang="ts">
	import type { Snippet } from "svelte";

	let {
		id,
		label,
		mono = false,
		changed,
		moved,
		problem,
		disabled,
		onreset,
		children,
		actions
	}: {
		/** Of the input the label names. */
		id: string;
		label: string;
		/** Set for names that are identifiers, such as registered keys. */
		mono?: boolean;
		changed: boolean;
		/** The server's value changed since the person began to edit. */
		moved: boolean;
		problem?: string;
		disabled: boolean;
		onreset: () => void;
		children: Snippet;
		actions?: Snippet;
	} = $props();
</script>

<div class="field" class:changed>
	<div class="head">
		<label for={id} class:mono>{label}</label>
		{#if changed}<span class="mark">changed</span>{/if}
		{#if moved}<span class="mark moved">changed on the server meanwhile</span>{/if}
		<div class="actions">
			{#if actions}{@render actions()}{/if}
			{#if changed || moved}
				<button type="button" {disabled} onclick={onreset} aria-label={`Reset ${label}`}>Reset</button>
			{/if}
		</div>
	</div>
	{@render children()}
	{#if problem}<p class="problem" id={`${id}-problem`} role="alert">{problem}</p>{/if}
</div>

<style>
	.field {
		display: flex;
		flex-direction: column;
		gap: 6px;
		padding-left: 12px;
		border-left: 3px solid transparent;
	}
	.field.changed {
		border-left-color: var(--accent);
	}
	.head {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 8px;
		min-height: 28px;
	}
	label {
		font-weight: 600;
		overflow-wrap: anywhere;
	}
	.mark {
		font-size: 12px;
		padding: 0 8px;
		border-radius: 999px;
		background: var(--accent-subtle);
	}
	.mark.moved {
		background: transparent;
		border: 1px solid var(--warning);
	}
	.actions {
		margin-left: auto;
		display: flex;
		gap: 4px;
	}
	.actions :global(button) {
		border: 0;
		background: transparent;
		color: var(--accent);
		font: inherit;
		font-size: 13px;
		cursor: pointer;
		padding: 4px 8px;
		border-radius: var(--radius-control);
	}
	.actions :global(button:hover) {
		background: var(--surface-hover);
	}
	.actions :global(button:disabled) {
		color: var(--ink-muted);
		cursor: default;
		background: transparent;
	}
	.field :global(:is(input, textarea, select)) {
		font: inherit;
		color: var(--ink);
		background: var(--surface-raised);
		width: 100%;
		min-width: 0;
		border: 1px solid var(--line-strong);
		border-radius: var(--radius-control);
		padding: 6px 10px;
		min-height: 34px;
	}
	.field :global(textarea) {
		resize: vertical;
	}
	.field :global(textarea.mono),
	.field :global(input.mono) {
		font-family: var(--font-mono);
		font-size: 13px;
	}
	.field :global(:is(input, textarea)[readonly]),
	.field :global(select:disabled) {
		background: var(--surface-sunken);
	}
	.field :global([aria-invalid="true"]) {
		border-color: var(--failure);
	}
	.problem {
		margin: 0;
		color: var(--failure-text);
		font-size: 13px;
	}
</style>
