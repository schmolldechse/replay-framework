<script lang="ts" generics="Payload = unknown">
	import { createAttachmentKey, type Attachment } from "svelte/attachments";
	import { findTooltipRootContext } from "./tooltip-context.svelte.ts";
	import type { TooltipTether } from "./tooltip-tether.svelte.ts";
	import type { TooltipTriggerProps } from "./types.ts";

	const uid = $props.id();

	let {
		id = uid,
		type = "button",
		disabled = false,
		payload,
		tether,
		class: className,
		children,
		child,
		ref = $bindable(null),
		onpointerenter,
		onpointerleave,
		onpointerdown,
		onclick,
		onfocus,
		onblur,
		"aria-describedby": describedBy,
		...restProps
	}: TooltipTriggerProps<Payload> = $props();

	const root = findTooltipRootContext();
	// svelte-ignore state_referenced_locally (a trigger keeps the tether it started with)
	const link = (tether ?? root?.tether) as TooltipTether<Payload> | undefined;
	if (!link) throw new Error("TooltipTrigger must be inside TooltipRoot or have a tether.");

	// A press focuses the button, and a tap focuses it later: neither is a
	// reason to show the tooltip. Plain variables, only handlers read them.
	let pressing = false;
	let touched = false;

	const register: Attachment<HTMLElement> = (element) =>
		link.add({
			id: id as string,
			element,
			get payload() {
				return payload;
			}
		});
	const registerKey = createAttachmentKey();

	type Handled<Kind extends Event> = Kind & { currentTarget: EventTarget & HTMLButtonElement };

	const attributes = $derived({
		...restProps,
		id,
		type,
		class: className,
		"aria-describedby": [describedBy, link.controller?.describedBy(id as string)].filter(Boolean).join(" ") || undefined,
		"data-component": "tooltip-trigger",
		"data-state": link.controller?.stateOf(id as string) ?? "closed",
		"data-disabled": disabled ? "" : undefined,
		onpointerenter(event: Handled<PointerEvent>) {
			onpointerenter?.(event);
			if (!event.defaultPrevented && !disabled && event.pointerType !== "touch") link.controller?.enter(id as string);
		},
		onpointerleave(event: Handled<PointerEvent>) {
			onpointerleave?.(event);
			if (event.pointerType !== "touch") link.controller?.leave();
		},
		onpointerdown(event: Handled<PointerEvent>) {
			onpointerdown?.(event);
			pressing = true;
			touched = event.pointerType === "touch";
			document.addEventListener("pointerup", () => (pressing = false), { once: true });
			link.controller?.press();
		},
		onclick(event: Handled<MouseEvent>) {
			onclick?.(event);
			link.controller?.press();
		},
		onfocus(event: Handled<FocusEvent>) {
			onfocus?.(event);
			if (!event.defaultPrevented && !disabled && !pressing && !touched) {
				link.controller?.focus(id as string, event.currentTarget);
			}
		},
		onblur(event: Handled<FocusEvent>) {
			onblur?.(event);
			touched = false;
			link.controller?.blur(event.relatedTarget);
		},
		[registerKey]: register
	});
</script>

{#if child}
	{@render child({ props: attributes })}
{:else}
	<button bind:this={ref} {...attributes}>
		{@render children?.()}
	</button>
{/if}
