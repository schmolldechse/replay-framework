<script lang="ts">
	import type { HTMLInputAttributes } from "svelte/elements";
	import { describedBy } from "./helpers.ts";
	import { findInputContext } from "./input-context.svelte.ts";
	import type { InputControlProps, InputValue } from "./types.ts";

	let {
		type = "text",
		value = $bindable(),
		onValueChange,
		onFilesChange,
		dropLabel,
		id,
		disabled = false,
		readonly = false,
		required = false,
		class: className,
		child,
		ref = $bindable(null),
		onchange,
		oninput,
		"aria-describedby": ownDescribedBy,
		"aria-invalid": ownInvalid,
		"data-value-kind": valueKind = "text",
		...restProps
	}: InputControlProps = $props();

	const field = findInputContext();

	let dragging = $state(false);
	let chosen = $state<string[]>([]);

	const inactive = $derived(Boolean(field?.disabled || disabled));

	const attributes = $derived({
		...restProps,
		type,
		id,
		disabled: inactive,
		readonly: Boolean(field?.readonly || readonly),
		required: Boolean(field?.required || required),
		class: className,
		"aria-invalid": field?.invalid ? true : ownInvalid,
		"aria-describedby": describedBy(
			field?.hasDescription && field.descriptionId,
			field?.invalid && field.errorId,
			ownDescribedBy
		),
		"data-in-field": field ? "" : undefined,
		"data-value-kind": valueKind,
		"data-filled": value === undefined || value === null || value === "" ? undefined : ""
	});

	function change(next: InputValue) {
		value = next;
		onValueChange?.(next);
	}

	/** What a `child` element needs to work like the built-in one. */
	const childProps = $derived({
		...attributes,
		value: value ?? "",
		"data-input-control": "",
		onchange,
		oninput: (event: Event & { currentTarget: EventTarget & HTMLInputElement }) => {
			const target = event.currentTarget;
			change(type === "number" ? (target.value === "" ? null : Number(target.value)) : target.value);
			oninput?.(event);
		}
	});

	function choose(event: Event & { currentTarget: EventTarget & HTMLInputElement }) {
		const files = Array.from(event.currentTarget.files ?? []);
		chosen = files.map((file) => file.name);
		onFilesChange?.(files);
		onchange?.(event);
	}

	// A dropped file takes the same way as a chosen one: it is put into the
	// input, which then reports the change.
	function drop(event: DragEvent) {
		event.preventDefault();
		dragging = false;
		if (inactive || !ref || !event.dataTransfer?.files.length) return;
		const transfer = new DataTransfer();
		for (const file of Array.from(event.dataTransfer.files).slice(0, ref.multiple ? undefined : 1)) {
			transfer.items.add(file);
		}
		ref.files = transfer.files;
		ref.dispatchEvent(new Event("change", { bubbles: true }));
	}

	function enter(event: DragEvent) {
		if (inactive || !event.dataTransfer?.types.includes("Files")) return;
		event.preventDefault();
		dragging = true;
	}
</script>

{#if child}
	{@render child({ props: childProps })}
{:else if type === "file"}
	<div
		class="drop-area"
		role="group"
		data-input-control
		data-in-field={field ? "" : undefined}
		data-dragging={dragging ? "" : undefined}
		ondragenter={enter}
		ondragover={enter}
		ondragleave={(event) => {
			if (!event.currentTarget.contains(event.relatedTarget as Node | null)) dragging = false;
		}}
		ondrop={drop}
	>
		<input bind:this={ref} {...attributes as HTMLInputAttributes} {oninput} onchange={choose} />
		<span class="hint" aria-hidden="true">
			{dropLabel ?? (restProps.multiple ? "or drop files here" : "or drop a file here")}
		</span>
		{#if chosen.length > 1}
			<span class="chosen" aria-live="polite">{chosen.join(", ")}</span>
		{/if}
	</div>
{:else}
	<input
		bind:this={ref}
		{...attributes as HTMLInputAttributes}
		bind:value={() => value, change}
		data-input-control
		{onchange}
		{oninput}
	/>
{/if}

<style>
	:global(input[data-input-control]),
	.drop-area {
		box-sizing: border-box;
		width: 100%;
		min-width: 0;
		border: var(--input-line-width, 1px) solid var(--input-line, var(--line-control));
		border-radius: var(--radius-control);
		background: transparent;
		color: var(--ink);
		font: 400 0.875rem/1.4 var(--font-sans);
		transition: border-color 150ms ease;
	}

	:global(input[data-input-control]) {
		height: 36px;
		padding: 0 11px;
		outline: none;
	}

	/* Inside a field the root draws the top line. */
	:global(input[data-input-control][data-in-field]),
	.drop-area[data-in-field] {
		border-top: 0;
		border-radius: 0 0 var(--radius-control) var(--radius-control);
	}

	:global(input[data-input-control][data-in-field]) {
		height: 28px;
	}

	/* On its own a control shows its states itself. */
	:global(input[data-input-control]:not([data-in-field]):hover) {
		--input-line: var(--ink-secondary);
	}

	:global(input[data-input-control]:not([data-in-field]):focus) {
		--input-line: var(--accent);
		--input-line-width: 2px;
	}

	:global(input[data-input-control]:not([data-in-field])[aria-invalid="true"]) {
		--input-line: var(--failure);
	}

	:global(input[data-input-control]:not([data-in-field]):disabled) {
		opacity: 0.45;
	}

	:global(input[data-input-control]:disabled) {
		cursor: not-allowed;
	}

	:global(input[data-input-control]::placeholder) {
		color: var(--ink-muted);
		opacity: 0.8;
	}

	:global(input[data-input-control][data-value-kind="record"]) {
		font-family: var(--font-mono);
		font-size: 0.8125rem;
		font-variant-numeric: tabular-nums;
	}

	.drop-area {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 4px 8px;
		padding: 0 7px 2px;
	}

	.drop-area[data-dragging] {
		border-style: dashed;
		border-color: var(--accent);
		background: var(--surface-selected);
	}

	.drop-area input {
		max-width: 100%;
		color: var(--ink-secondary);
		font: 400 0.8125rem var(--font-sans);
	}

	.drop-area input::file-selector-button {
		height: 28px;
		margin-right: 8px;
		border: 1px solid var(--line-control);
		border-bottom-width: 3px;
		border-radius: var(--radius-control);
		background: var(--surface-raised);
		padding: 0 10px;
		color: var(--ink);
		font: 600 0.75rem var(--font-sans);
		cursor: pointer;
	}

	.drop-area input:disabled,
	.drop-area input:disabled::file-selector-button {
		cursor: not-allowed;
	}

	.hint {
		color: var(--ink-muted);
		font-size: 0.75rem;
	}

	.chosen {
		width: 100%;
		font-size: 0.8125rem;
		overflow-wrap: anywhere;
	}

	@media (pointer: coarse) {
		:global(input[data-input-control]) {
			height: 44px;
		}

		:global(input[data-input-control][data-in-field]) {
			height: 36px;
		}
	}

	/* High contrast modes drop the line colors, so focus gets an outline there. */
	@media (forced-colors: active) {
		:global(input[data-input-control]:focus) {
			outline: 2px solid;
		}
	}
</style>
