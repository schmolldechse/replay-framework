<script lang="ts">
	// The input of a value without parts, by what its shape says it is.
	import { InputControl, InputRoot, InputTextarea } from "#lib/components/ui/input/index.ts";
	import {
		SelectContent,
		SelectItem,
		SelectRoot,
		SelectTrigger,
		SelectValue,
		SelectViewport
	} from "#lib/components/ui/select/index.ts";
	import { ToggleGroupItem, ToggleGroupRoot } from "#lib/components/ui/toggle-group/index.ts";
	import type { Shape } from "#lib/edit/shape.ts";
	import { Num, type Value } from "#lib/edit/value.ts";

	let {
		shape,
		value,
		label,
		invalid = false,
		disabled,
		onchange
	}: {
		shape: Shape;
		value: Value;
		/** What a screen reader calls the input. */
		label: string;
		invalid?: boolean;
		/** The session has ended: what is there stays to be read and copied. */
		disabled: boolean;
		onchange: (next: Value) => void;
	} = $props();

	const HINTS: Record<string, string> = {
		uuid: "UUID",
		duration: "PT30S",
		instant: "2026-12-07T10:15:30Z",
		key: "minecraft:overworld",
		uri: "https://"
	};

	const text = $derived(value instanceof Num ? value.text : String(value));
	const numeric = $derived(shape.kind === "integer" || shape.kind === "number");
	const format = $derived(shape.kind === "text" ? shape.format : undefined);
</script>

{#if shape.kind === "boolean"}
	<ToggleGroupRoot
		type="single"
		size="compact"
		selectionRequired
		{disabled}
		aria-label={label}
		value={String(value)}
		onValueChange={(next) => next && onchange(next === "true")}
	>
		<ToggleGroupItem value="true">true</ToggleGroupItem>
		<ToggleGroupItem value="false">false</ToggleGroupItem>
	</ToggleGroupRoot>
{:else if shape.kind === "choice"}
	<SelectRoot
		type="single"
		value={text}
		onValueChange={(next) => onchange(String(next))}
		items={shape.values.map((entry) => ({ value: entry, label: entry }))}
		allowDeselect={false}
		{disabled}
	>
		<SelectTrigger aria-label="{label}: {text}"><SelectValue /></SelectTrigger>
		<SelectContent>
			<SelectViewport>
				{#each shape.values as entry (entry)}
					<SelectItem value={entry} label={entry}>{entry}</SelectItem>
				{/each}
			</SelectViewport>
		</SelectContent>
	</SelectRoot>
{:else}
	<InputRoot {invalid} readonly={disabled}>
		{#if format === "plain" && text.includes("\n")}
			<InputTextarea aria-label={label} rows={3} value={text} onValueChange={onchange} />
		{:else}
			<InputControl
				aria-label={label}
				data-value-kind={format === "plain" ? "text" : "record"}
				inputmode={numeric ? "decimal" : undefined}
				autocomplete="off"
				spellcheck={format === "plain"}
				placeholder={format ? HINTS[format] : undefined}
				value={text}
				onValueChange={(next) => onchange(numeric ? new Num(String(next ?? "")) : String(next ?? ""))}
			/>
		{/if}
	</InputRoot>
{/if}
