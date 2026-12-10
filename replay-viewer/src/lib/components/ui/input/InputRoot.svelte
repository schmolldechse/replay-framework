<script lang="ts">
	import type { Attachment } from "svelte/attachments";
	import { setInputContext } from "./input-context.svelte.ts";
	import type { InputRootProps, InputState } from "./types.ts";

	const generated = $props.id();

	let {
		id = generated,
		disabled = false,
		readonly = false,
		required = false,
		invalid = false,
		hasDescription = false,
		class: className,
		children,
		child,
		ref = $bindable(null),
		...restProps
	}: InputRootProps = $props();

	setInputContext({
		get descriptionId() {
			return `${id}-description`;
		},
		get errorId() {
			return `${id}-error`;
		},
		get disabled() {
			return disabled;
		},
		get readonly() {
			return readonly;
		},
		get required() {
			return required;
		},
		get invalid() {
			return invalid;
		},
		get hasDescription() {
			return hasDescription;
		}
	});

	const status = $derived<InputState>(disabled ? "disabled" : invalid ? "invalid" : "default");

	const attributes = $derived({
		...restProps,
		id,
		class: className,
		"data-component": "input",
		"data-state": status,
		"data-disabled": disabled ? "" : undefined,
		"data-readonly": readonly ? "" : undefined,
		"data-required": required ? "" : undefined
	});

	// Warns while developing about a part that is missing. The attachment runs
	// again when `invalid` or `hasDescription` change.
	const checkParts: Attachment<HTMLDivElement> = (element) => {
		const expected: [boolean, string, string][] = [
			[true, "[data-input-control]", "InputControl or InputTextarea"],
			[hasDescription, "[data-input-description]", "InputDescription"],
			[invalid, "[data-input-error]", "InputError"]
		];
		queueMicrotask(() => {
			if (!element.isConnected) return;
			for (const [needed, selector, name] of expected) {
				if (needed && !element.querySelector(selector)) console.warn(`InputRoot is missing an ${name}.`);
			}
		});
	};
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<div bind:this={ref} {...attributes} {@attach import.meta.env.DEV && checkParts}>
		{@render children?.()}
	</div>
{/if}

<style>
	/* The root owns the state of the frame; label and control read these. */
	:global([data-component="input"]) {
		--input-line: var(--line-control);
		--input-line-width: 1px;
		--input-label-ink: var(--ink-muted);
		display: grid;
		min-width: 0;
		align-content: start;
		grid-template-columns: 8px minmax(0, max-content) minmax(8px, 1fr);
	}

	:global([data-component="input"] > *) {
		grid-column: 1 / -1;
	}

	/* The top line of the frame is drawn in two corners, left and right of the
	   `Label`. Nothing is painted behind the label, so the gap works on every
	   surface, and without a label the line is closed. */
	:global([data-component="input"]::before),
	:global([data-component="input"]::after) {
		height: 8px;
		grid-row: 1;
		align-self: end;
		border-top: var(--input-line-width) solid var(--input-line);
		content: "";
		transition: border-color 150ms ease;
	}

	:global([data-component="input"]::before) {
		grid-column: 1;
		border-left: var(--input-line-width) solid var(--input-line);
		border-top-left-radius: var(--radius-control);
	}

	:global([data-component="input"]::after) {
		grid-column: 3;
		border-right: var(--input-line-width) solid var(--input-line);
		border-top-right-radius: var(--radius-control);
	}

	:global([data-component="input"] > [data-component="label"]) {
		overflow: hidden;
		grid-area: 1 / 2;
		padding: 0 4px;
		color: var(--input-label-ink);
		font-size: 0.75rem;
		line-height: 16px;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	:global([data-component="input"]:has([data-input-control]:hover)) {
		--input-line: var(--ink-secondary);
	}

	:global([data-component="input"][data-readonly]:has([data-input-control])) {
		--input-line: color-mix(in srgb, var(--ink) 14%, transparent);
	}

	:global([data-component="input"]:has([data-input-control]:focus-within)) {
		--input-line: var(--accent);
		--input-line-width: 2px;
		--input-label-ink: var(--accent);
	}

	:global([data-component="input"][data-state="invalid"]:has([data-input-control])) {
		--input-line: var(--failure);
		--input-label-ink: var(--failure-text);
	}

	:global([data-component="input"][data-state="disabled"]:has([data-input-control])) {
		--input-line: var(--line-control);
		opacity: 0.45;
	}

	:global([data-component="input"][data-state="disabled"] > [data-component="label"]) {
		cursor: not-allowed;
	}
</style>
