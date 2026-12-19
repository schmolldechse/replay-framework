import { untrack } from "svelte";
import type { Attachment } from "svelte/attachments";
import { shouldDismiss } from "./helpers.ts";
import type { TooltipRootContext } from "./tooltip-context.svelte.ts";
import type { TooltipDismissBehavior } from "./types.ts";

export type TooltipPhase = "starting" | "ending" | undefined;

export interface PresenceOptions {
	root: TooltipRootContext;
	/** Shown in the top layer, as `popover="manual"`. */
	popover: boolean;
	setPhase(phase: TooltipPhase): void;
	/** Keeps the element rendered while it fades out. */
	setLingering(lingering: boolean): void;
	/** The consumer's handlers and behaviors, read when an event arrives. */
	dismissal(): {
		onEscapeKeydown?: (event: KeyboardEvent) => void;
		escapeKeydownBehavior: TooltipDismissBehavior;
		onInteractOutside?: (event: PointerEvent) => void;
		onFocusOutside?: (event: FocusEvent) => void;
		interactOutsideBehavior: TooltipDismissBehavior;
	};
}

/** Shows and hides the content, and listens for what closes it while it is open. */
export function presence(options: PresenceOptions): Attachment<HTMLElement> {
	const { root } = options;

	return (element) => {
		let generation = 0;
		let stopListening: (() => void) | undefined;
		const close = () => root.dismiss();

		const nested = () => element.parentElement?.closest("dialog[open], [popover]:popover-open") != null;
		const outside = (target: EventTarget | null) => !element.contains(target as Node) && !root.anchor?.contains(target as Node);

		function listen() {
			const keydown = (event: KeyboardEvent) => {
				if (event.key !== "Escape") return;
				const dismissal = options.dismissal();
				dismissal.onEscapeKeydown?.(event);
				if (event.defaultPrevented || !shouldDismiss(dismissal.escapeKeydownBehavior, nested())) return;
				// Also keeps a surrounding dialog from closing with the same key.
				event.preventDefault();
				close();
			};
			const press = (event: PointerEvent) => {
				if (!outside(event.target)) return;
				const dismissal = options.dismissal();
				dismissal.onInteractOutside?.(event);
				if (!event.defaultPrevented && shouldDismiss(dismissal.interactOutsideBehavior, nested())) close();
			};
			const focus = (event: FocusEvent) => {
				if (!outside(event.target)) return;
				const dismissal = options.dismissal();
				dismissal.onFocusOutside?.(event);
				if (!event.defaultPrevented && shouldDismiss(dismissal.interactOutsideBehavior, nested())) close();
			};
			document.addEventListener("keydown", keydown, true);
			document.addEventListener("pointerdown", press, true);
			document.addEventListener("focusin", focus, true);
			return () => {
				document.removeEventListener("keydown", keydown, true);
				document.removeEventListener("pointerdown", press, true);
				document.removeEventListener("focusin", focus, true);
			};
		}

		/** Calls `done` after the transitions of this change, unless another one started. */
		function afterTransition(current: number, done: () => void) {
			requestAnimationFrame(() => {
				if (current !== generation) return;
				options.setPhase(undefined);
				requestAnimationFrame(async () => {
					await Promise.allSettled(element.getAnimations().map((animation) => animation.finished));
					if (current === generation) done();
				});
			});
		}

		function show() {
			const current = ++generation;
			options.setLingering(true);
			if (options.popover && !element.matches(":popover-open")) element.showPopover();
			root.provider.activate(close);
			stopListening ??= listen();
			options.setPhase("starting");
			afterTransition(current, () => root.completed(true));
		}

		function hide() {
			const current = ++generation;
			stopListening?.();
			stopListening = undefined;
			root.provider.deactivate(close);
			options.setPhase("ending");
			requestAnimationFrame(async () => {
				await Promise.allSettled(element.getAnimations().map((animation) => animation.finished));
				if (current !== generation) return;
				if (options.popover && element.matches(":popover-open")) element.hidePopover();
				options.setPhase(undefined);
				options.setLingering(false);
				root.completed(false);
			});
		}

		// An effect, because showing a popover and listening on the document are
		// outside Svelte, and `open` can also be set by the consumer.
		let wasOpen = false;
		$effect(() => {
			const open = root.open;
			untrack(() => {
				if (open) show();
				else if (wasOpen) hide();
				wasOpen = open;
			});
		});

		return () => {
			generation++;
			stopListening?.();
			root.provider.deactivate(close);
		};
	};
}
