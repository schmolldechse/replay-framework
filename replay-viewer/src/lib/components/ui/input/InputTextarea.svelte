<script lang="ts">
	import { describedBy } from "./helpers.ts";
	import { findInputContext } from "./input-context.svelte.ts";
	import type { InputTextareaProps } from "./types.ts";

	let {
		value = $bindable(""),
		onValueChange,
		id,
		rows = 3,
		disabled = false,
		readonly = false,
		required = false,
		class: className,
		child,
		ref = $bindable(null),
		oninput,
		"aria-describedby": ownDescribedBy,
		"aria-invalid": ownInvalid,
		"data-value-kind": valueKind = "text",
		...restProps
	}: InputTextareaProps = $props();

	const field = findInputContext();

	const attributes = $derived({
		...restProps,
		id,
		rows,
		disabled: Boolean(field?.disabled || disabled),
		readonly: Boolean(field?.readonly || readonly),
		required: Boolean(field?.required || required),
		class: className,
		"aria-invalid": field?.invalid ? true : ownInvalid,
		"aria-describedby": describedBy(
			field?.hasDescription && field.descriptionId,
			field?.invalid && field.errorId,
			ownDescribedBy
		),
		"data-input-control": "",
		"data-in-field": field ? "" : undefined,
		"data-value-kind": valueKind,
		"data-filled": value ? "" : undefined
	});

	function change(next: string) {
		value = next;
		onValueChange?.(next);
	}

	const childProps = $derived({
		...attributes,
		value,
		oninput: (event: Event & { currentTarget: EventTarget & HTMLTextAreaElement }) => {
			change(event.currentTarget.value);
			oninput?.(event);
		}
	});
</script>

{#if child}
	{@render child({ props: childProps })}
{:else}
	<textarea bind:this={ref} {...attributes} bind:value={() => value, change} {oninput}></textarea>
{/if}

<style>
	:global(textarea[data-input-control]) {
		box-sizing: border-box;
		width: 100%;
		min-width: 0;
		border: var(--input-line-width, 1px) solid var(--input-line, var(--line-control));
		border-radius: var(--radius-control);
		background: transparent;
		padding: 6px 11px;
		color: var(--ink);
		font: 400 0.875rem/1.4 var(--font-sans);
		outline: none;
		resize: vertical;
		transition: border-color 150ms ease;
	}

	:global(textarea[data-input-control][data-in-field]) {
		border-top: 0;
		border-radius: 0 0 var(--radius-control) var(--radius-control);
		padding-top: 2px;
	}

	:global(textarea[data-input-control]:not([data-in-field]):hover) {
		--input-line: var(--ink-secondary);
	}

	:global(textarea[data-input-control]:not([data-in-field]):focus) {
		--input-line: var(--accent);
		--input-line-width: 2px;
	}

	:global(textarea[data-input-control]:not([data-in-field])[aria-invalid="true"]) {
		--input-line: var(--failure);
	}

	:global(textarea[data-input-control]:not([data-in-field]):disabled) {
		opacity: 0.45;
	}

	:global(textarea[data-input-control]:disabled) {
		cursor: not-allowed;
	}

	:global(textarea[data-input-control]::placeholder) {
		color: var(--ink-muted);
		opacity: 0.8;
	}

	:global(textarea[data-input-control][data-value-kind="record"]) {
		font-family: var(--font-mono);
		font-size: 0.8125rem;
	}

	@media (forced-colors: active) {
		:global(textarea[data-input-control]:focus) {
			outline: 2px solid;
		}
	}
</style>
