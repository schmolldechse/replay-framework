import { tick, untrack } from "svelte";
import type { Attachment } from "svelte/attachments";
import { shouldDismiss } from "./helpers.ts";
import type { SelectContext } from "./select-context.svelte.ts";
import type { SelectDismissBehavior } from "./types.ts";

export type SelectPhase = "starting" | "ending" | undefined;

export interface PresenceOptions {
	select: SelectContext;
	/** Shown in the top layer, as `popover="manual"`. */
	popover: boolean;
	setPhase(phase: SelectPhase): void;
	/** Keeps the element shown while it fades out. */
	setLingering(lingering: boolean): void;
	/** The consumer's props, read when they are needed. */
	settings(): {
		forceMount: boolean;
		preventScroll: boolean;
		trapFocus: boolean;
		onOpenAutoFocus?: (event: Event) => void;
		onCloseAutoFocus?: (event: Event) => void;
		onEscapeKeydown?: (event: KeyboardEvent) => void;
		escapeKeydownBehavior: SelectDismissBehavior;
		onInteractOutside?: (event: PointerEvent) => void;
		onFocusOutside?: (event: FocusEvent) => void;
		interactOutsideBehavior: SelectDismissBehavior;
	};
}

/** Shows and hides the list, moves the focus and listens for what closes it. */
export function presence(options: PresenceOptions): Attachment<HTMLElement> {
	const { select } = options;

	return (element) => {
		let generation = 0;
		let release: (() => void) | undefined;

		const nested = () => element.parentElement?.closest("dialog[open], [popover]:popover-open") != null;
		const outside = (target: EventTarget | null) =>
			!element.contains(target as Node) && !select.trigger?.contains(target as Node);

		function listen() {
			const keydown = (event: KeyboardEvent) => {
				const settings = options.settings();
				if (event.key === "Tab" && settings.trapFocus) {
					event.preventDefault();
					return;
				}
				if (event.key !== "Escape") return;
				settings.onEscapeKeydown?.(event);
				if (event.defaultPrevented || !shouldDismiss(settings.escapeKeydownBehavior, nested())) return;
				// Also keeps a surrounding dialog from closing with the same key.
				event.preventDefault();
				select.setOpen(false);
			};
			const press = (event: PointerEvent) => {
				if (!outside(event.target)) return;
				const settings = options.settings();
				settings.onInteractOutside?.(event);
				if (!event.defaultPrevented && shouldDismiss(settings.interactOutsideBehavior, nested())) {
					select.setOpen(false);
				}
			};
			const focus = (event: FocusEvent) => {
				if (!outside(event.target)) return;
				const settings = options.settings();
				settings.onFocusOutside?.(event);
				if (!event.defaultPrevented && shouldDismiss(settings.interactOutsideBehavior, nested())) {
					select.setOpen(false);
				}
			};
			document.addEventListener("keydown", keydown, true);
			document.addEventListener("pointerdown", press, true);
			document.addEventListener("focusin", focus, true);

			const page = document.documentElement;
			const overflow = page.style.overflow;
			const locked = options.settings().preventScroll;
			if (locked) page.style.overflow = "hidden";

			return () => {
				document.removeEventListener("keydown", keydown, true);
				document.removeEventListener("pointerdown", press, true);
				document.removeEventListener("focusin", focus, true);
				if (locked) page.style.overflow = overflow;
			};
		}

		/** Calls `done` after the transitions of this change, unless another one started. */
		function settled(current: number, done: () => void) {
			requestAnimationFrame(async () => {
				await Promise.allSettled(element.getAnimations().map((animation) => animation.finished));
				if (current === generation) done();
			});
		}

		async function show() {
			const current = ++generation;
			options.setLingering(true);
			options.setPhase("starting");
			if (options.popover && !element.matches(":popover-open")) element.showPopover();
			release ??= listen();

			// The element is rendered and placed after this.
			await tick();
			if (current !== generation) return;
			const event = new Event("openautofocus", { cancelable: true });
			options.settings().onOpenAutoFocus?.(event);
			if (!event.defaultPrevented) select.listbox?.focus({ preventScroll: true });
			select.startHighlight();

			requestAnimationFrame(() => {
				if (current !== generation) return;
				options.setPhase(undefined);
				settled(current, () => select.completed(true));
			});
		}

		function restoreFocus() {
			// Only if the focus is still in the list: it may have moved on already.
			if (!element.contains(document.activeElement)) return;
			const event = new Event("closeautofocus", { cancelable: true });
			options.settings().onCloseAutoFocus?.(event);
			if (!event.defaultPrevented) select.trigger?.focus({ preventScroll: true });
		}

		function hide() {
			const current = ++generation;
			release?.();
			release = undefined;
			restoreFocus();
			select.highlight(undefined);
			options.setPhase("ending");
			settled(current, () => {
				if (options.popover && !options.settings().forceMount && element.matches(":popover-open")) {
					element.hidePopover();
				}
				options.setPhase(undefined);
				options.setLingering(false);
				select.completed(false);
			});
		}

		// An effect, because showing a popover, moving the focus and listening on
		// the document are outside Svelte, and `open` can be set by the consumer.
		let wasOpen = false;
		$effect(() => {
			const open = select.open;
			untrack(() => {
				if (open) void show();
				else if (wasOpen) hide();
				else if (options.popover && options.settings().forceMount) element.showPopover();
				wasOpen = open;
			});
		});

		return () => {
			generation++;
			release?.();
		};
	};
}
