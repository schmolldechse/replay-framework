<script lang="ts">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import Button from "#lib/components/ui/Button.svelte";
	import { getDialogContext } from "./dialog-context.svelte.ts";
	import type { DialogTriggerProps } from "./types.ts";

	let { ref = $bindable(null), onclick, ...restProps }: DialogTriggerProps = $props();

	const dialog = getDialogContext("DialogTrigger");
	const registerKey = createAttachmentKey();
	const register: Attachment<HTMLElement> = (element) => dialog.addTrigger(element);

	function click(event: MouseEvent) {
		(onclick as ((event: MouseEvent) => void) | undefined)?.(event);
		if (event.defaultPrevented) return;
		dialog.useTrigger(event.currentTarget as HTMLElement);
		dialog.setOpen(!dialog.open, "trigger");
	}

	const attributes = $derived({
		...restProps,
		"aria-haspopup": "dialog" as const,
		"aria-expanded": dialog.open,
		"aria-controls": dialog.contentId,
		"data-dialog-trigger": "",
		onclick: click,
		[registerKey]: register
	} as unknown as DialogTriggerProps);
</script>

<Button bind:ref {...attributes} />
