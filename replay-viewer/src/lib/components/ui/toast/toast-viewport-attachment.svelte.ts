import { untrack } from "svelte";
import type { Attachment } from "svelte/attachments";
import type { ToastProviderContext } from "./toast-context.svelte.ts";

export interface ViewportOptions {
	provider: ToastProviderContext;
	hotkey(): string;
	count(): number;
}

const TOAST = '[data-component="toast"]:not([data-ending-style], [data-limited])';

/** Shows the toasts above the page and listens for what pauses their time. */
export function viewport(
	options: ViewportOptions,
	register: (passFocus: (from: HTMLElement) => void) => void
): Attachment<HTMLElement> {
	const { provider } = options;

	return (element) => {
		let origin: HTMLElement | null = null;
		let modals = 0;

		const inside = (target: EventTarget | null) => target instanceof Node && element.contains(target);
		const toasts = () => [...element.querySelectorAll<HTMLElement>(TOAST)];
		const goBack = () => {
			if (origin?.isConnected) origin.focus({ preventScroll: true });
			else (document.activeElement as HTMLElement | null)?.blur();
		};

		register((from) => {
			const active = document.activeElement as HTMLElement | null;
			if (!active || !from.contains(active)) return;
			// A pointer user is not walked through the toasts.
			if (!active.matches(":focus-visible")) return active.blur();
			const next = toasts().find((toast) => toast !== from);
			if (next) next.focus({ preventScroll: true });
			else goBack();
		});

		const keydown = (event: KeyboardEvent) => {
			if (event.key === options.hotkey()) {
				if (inside(document.activeElement)) {
					event.preventDefault();
					goBack();
					return;
				}
				const front = toasts()[0];
				if (!front) return;
				event.preventDefault();
				origin = document.activeElement as HTMLElement | null;
				front.focus({ preventScroll: true });
			}
		};
		const focusin = (event: FocusEvent) => {
			if (!inside(event.relatedTarget) && event.relatedTarget instanceof HTMLElement) origin = event.relatedTarget;
			provider.setFocused(true);
		};
		const focusout = (event: FocusEvent) => {
			if (!inside(event.relatedTarget)) provider.setFocused(false);
		};
		const pointerover = () => provider.setHovered(true);
		const pointerout = (event: PointerEvent) => {
			if (!inside(event.relatedTarget)) provider.setHovered(false);
		};
		const visibility = () => provider.setPageHidden(document.hidden);

		/** Puts the toasts on top again, above a dialog that was opened later. */
		const raise = () => {
			if (!element.matches(":popover-open") || element.contains(document.activeElement)) return;
			element.hidePopover();
			element.showPopover();
		};
		const dialogs = () => {
			const open = [...document.querySelectorAll("dialog:modal")].filter((dialog) => !dialog.contains(element));
			if (open.length > modals) raise();
			modals = open.length;
			provider.setBlocked(modals > 0);
		};
		const observer = new MutationObserver(dialogs);
		observer.observe(document.body, { subtree: true, childList: true, attributeFilter: ["open"] });

		document.addEventListener("keydown", keydown);
		document.addEventListener("visibilitychange", visibility);
		element.addEventListener("focusin", focusin);
		element.addEventListener("focusout", focusout);
		element.addEventListener("pointerover", pointerover);
		element.addEventListener("pointerout", pointerout);
		untrack(() => {
			visibility();
			dialogs();
		});

		// An effect, because the popover is shown by the browser, not by Svelte.
		$effect(() => {
			const count = options.count();
			untrack(() => {
				const shown = element.matches(":popover-open");
				if (count > 0 && !shown) element.showPopover();
				else if (count === 0 && shown) element.hidePopover();
				// A toast that goes away under the pointer leaves no event behind.
				if (count === 0) provider.setHovered(false);
				if (!element.contains(document.activeElement)) provider.setFocused(false);
			});
		});

		return () => {
			observer.disconnect();
			document.removeEventListener("keydown", keydown);
			document.removeEventListener("visibilitychange", visibility);
			element.removeEventListener("focusin", focusin);
			element.removeEventListener("focusout", focusout);
			element.removeEventListener("pointerover", pointerover);
			element.removeEventListener("pointerout", pointerout);
		};
	};
}
