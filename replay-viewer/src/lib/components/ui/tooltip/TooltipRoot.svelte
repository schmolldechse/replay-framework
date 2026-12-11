<script lang="ts" generics="Payload = unknown">
	import { onDestroy } from "svelte";
	import { getTooltipProviderContext, setTooltipRootContext } from "./tooltip-context.svelte.ts";
	import { createTether, type TooltipTether } from "./tooltip-tether.svelte.ts";
	import type { TooltipRootProps, TooltipState } from "./types.ts";

	/** Time to cross from the trigger to the content. */
	const GRACE = 120;

	const uid = $props.id();

	let {
		open = $bindable(false),
		onOpenChange,
		onOpenChangeComplete,
		triggerId = $bindable(),
		tether,
		delayDuration,
		disabled,
		disableHoverableContent,
		disableCloseOnTriggerClick,
		ignoreNonKeyboardFocus,
		children
	}: TooltipRootProps<Payload> = $props();

	const provider = getTooltipProviderContext("TooltipRoot");
	const own = createTether<Payload>();
	// svelte-ignore state_referenced_locally (a root keeps the tether it started with)
	const link: TooltipTether<Payload> = tether ?? own;

	const options = $derived({
		delayDuration: delayDuration ?? provider.options.delayDuration,
		disabled: disabled ?? provider.options.disabled,
		disableHoverableContent: disableHoverableContent ?? provider.options.disableHoverableContent,
		disableCloseOnTriggerClick: disableCloseOnTriggerClick ?? provider.options.disableCloseOnTriggerClick,
		ignoreNonKeyboardFocus: ignoreNonKeyboardFocus ?? provider.options.ignoreNonKeyboardFocus
	});

	const active = $derived(link.triggers.find((trigger) => trigger.id === triggerId) ?? link.triggers[0]);

	// Whether it opened without waiting; also true when the consumer opens it.
	let instant = $state(true);
	const openState = $derived<TooltipState>(!open ? "closed" : instant ? "instant-open" : "delayed-open");

	let opening: ReturnType<typeof setTimeout> | undefined;
	let closing: ReturnType<typeof setTimeout> | undefined;

	function cancel() {
		clearTimeout(opening);
		clearTimeout(closing);
	}

	function show(id: string, atOnce: boolean) {
		cancel();
		triggerId = id;
		instant = atOnce;
		if (open) return;
		open = true;
		onOpenChange?.(true);
	}

	function hide() {
		cancel();
		instant = true;
		if (!open) return;
		open = false;
		onOpenChange?.(false);
	}

	function leave() {
		cancel();
		if (open) closing = setTimeout(hide, options.disableHoverableContent ? 0 : GRACE);
	}

	link.controller = {
		stateOf: (id) => (active?.id === id ? openState : "closed"),
		describedBy: (id) => (open && active?.id === id ? `${uid}-content` : undefined),
		enter(id) {
			cancel();
			if (options.disabled) return;
			if (open) {
				if (id !== active?.id) show(id, true);
				return;
			}
			if (options.delayDuration <= 0 || provider.skipping()) show(id, true);
			else opening = setTimeout(() => show(id, false), options.delayDuration);
		},
		leave,
		press() {
			clearTimeout(opening);
			if (!options.disableCloseOnTriggerClick) hide();
		},
		focus(id, element) {
			if (options.disabled) return;
			if (options.ignoreNonKeyboardFocus && !element.matches(":focus-visible")) return;
			show(id, true);
		},
		blur(next) {
			clearTimeout(opening);
			// With a new focus target, the content decides: it may be inside it.
			if (next === null) hide();
		},
		removed(id) {
			if (open && id === triggerId) hide();
		}
	};

	setTooltipRootContext({
		tether: link as TooltipTether<unknown>,
		provider,
		get open() {
			return open;
		},
		get state() {
			return openState;
		},
		contentId: `${uid}-content`,
		get anchor() {
			return active?.element;
		},
		get hoverable() {
			return !options.disableHoverableContent;
		},
		hold: () => clearTimeout(closing),
		leave,
		dismiss: hide,
		completed(state) {
			// An opening by the consumer afterwards did not wait either.
			if (!state) instant = true;
			onOpenChangeComplete?.(state);
		}
	});

	onDestroy(() => {
		cancel();
		link.controller = undefined;
	});
</script>

{@render children?.({ open, payload: active?.payload })}
