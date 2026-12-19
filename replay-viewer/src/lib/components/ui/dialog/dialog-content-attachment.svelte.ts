import { tick, untrack } from "svelte";
import type { Attachment } from "svelte/attachments";
import type { DialogContext } from "./dialog-context.svelte.ts";
import { dismissedLayer } from "./helpers.ts";
import type { DialogContentProps, DialogDismissBehavior } from "./types.ts";

export type DialogPhase = "starting" | "ending" | undefined;

type Handlers =
	| "onEscapeKeydown"
	| "onInteractOutside"
	| "onFocusOutside"
	| "initialFocus"
	| "returnFocus"
	| "onOpenAutoFocus"
	| "onCloseAutoFocus";

type Settings = Pick<DialogContentProps, Handlers> & {
	closeOnEscape: boolean;
	closeOnOutsidePointer: boolean | undefined;
	escapeKeydownBehavior: DialogDismissBehavior;
	interactOutsideBehavior: DialogDismissBehavior;
	restoreFocus: boolean;
	preventScroll: boolean | undefined;
	restoreScrollDelay: number;
	preventOverflowTextSelection: boolean;
};

export interface PresenceOptions {
	dialog: DialogContext;
	setPhase(phase: DialogPhase): void;
	/** Keeps the content rendered while the dialog fades out. */
	setLingering(lingering: boolean): void;
	setModal(modal: boolean): void;
	/** The consumer's props, read when they are needed. */
	settings(): Settings;
}

interface Layer {
	escape(): DialogDismissBehavior;
	outsidePress(): DialogDismissBehavior;
	close(reason: "escape" | "outside"): void;
}

// The page has one top layer and one scroll position, so these are shared by
// all dialogs. Only the browser runs attachments.
const layers: Layer[] = [];
let locks = 0;
let unlocked = { overflow: "", gutter: "" };

function lockScroll(): () => void {
	const page = document.documentElement;
	if (locks++ === 0) {
		unlocked = { overflow: page.style.overflow, gutter: page.style.scrollbarGutter };
		// Keeps the page from moving when its scrollbar goes.
		if (window.innerWidth > page.clientWidth) page.style.scrollbarGutter = "stable";
		page.style.overflow = "hidden";
	}
	return () => {
		if (--locks > 0) return;
		page.style.overflow = unlocked.overflow;
		page.style.scrollbarGutter = unlocked.gutter;
	};
}

const TABBABLE = 'a[href], button, input:not([type="hidden"]), select, textarea, [tabindex]';

function firstTabbable(element: HTMLElement): HTMLElement | undefined {
	return [...element.querySelectorAll<HTMLElement>(TABBABLE)].find(
		(candidate) =>
			candidate.tabIndex >= 0 &&
			!candidate.matches(":disabled, [data-dialog-close='corner']") &&
			!candidate.closest("[inert]") &&
			candidate.checkVisibility()
	);
}

/** Keeps a selection that starts inside `element` from running into the page. */
function holdSelection(element: HTMLElement): () => void {
	const body = document.body.style;
	const previous = body.userSelect;
	body.userSelect = "none";
	element.style.userSelect = "text";
	const release = () => {
		body.userSelect = previous;
		element.style.userSelect = "";
		document.removeEventListener("pointerup", release);
	};
	document.addEventListener("pointerup", release);
	return release;
}

/** Shows and closes the dialog, moves the focus and listens for what closes it. */
export function presence(options: PresenceOptions): Attachment<HTMLDialogElement> {
	const { dialog } = options;

	return (element) => {
		let generation = 0;
		let modal = false;
		let before: HTMLElement | null = null;
		let unlisten: (() => void) | undefined;
		let unlock: (() => void) | undefined;
		let unnest: (() => void) | undefined;

		const layer: Layer = {
			escape: () => {
				const settings = options.settings();
				return settings.closeOnEscape ? settings.escapeKeydownBehavior : "ignore";
			},
			outsidePress: () => {
				const settings = options.settings();
				return (settings.closeOnOutsidePointer ?? modal) ? settings.interactOutsideBehavior : "ignore";
			},
			close: (reason) => dialog.setOpen(false, reason)
		};

		const outside = (event: Event) =>
			!element.contains(event.target as Node) && !dialog.trigger?.contains(event.target as Node);

		/** On the backdrop of a modal dialog the dialog itself is the target. */
		function pressedOutside(event: MouseEvent) {
			if (event.target !== element) return outside(event);
			const box = element.getBoundingClientRect();
			return event.clientX < box.left || event.clientX > box.right || event.clientY < box.top || event.clientY > box.bottom;
		}

		function dismissOutside() {
			const target = dismissedLayer(layers.map((other) => other.outsidePress()));
			if (target !== undefined) layers[target]!.close("outside");
		}

		function listen() {
			let selection: (() => void) | undefined;

			const keydown = (event: KeyboardEvent) => {
				// Something inside, such as an open list, may have used the key.
				if (event.key !== "Escape" || event.defaultPrevented || layers.at(-1) !== layer) return;
				options.settings().onEscapeKeydown?.(event);
				if (event.defaultPrevented) return;
				// Without this the browser closes a modal dialog on its own.
				if (modal) event.preventDefault();
				const target = dismissedLayer(layers.map((other) => other.escape()));
				if (target === undefined) return;
				event.preventDefault();
				layers[target]!.close("escape");
			};
			const press = (event: PointerEvent) => {
				if (layers.at(-1) !== layer || event.button !== 0) return;
				if (!pressedOutside(event)) {
					if (!modal && options.settings().preventOverflowTextSelection) selection = holdSelection(element);
					return;
				}
				options.settings().onInteractOutside?.(event);
				if (!event.defaultPrevented) dismissOutside();
			};
			const focus = (event: FocusEvent) => {
				if (layers.at(-1) !== layer || !outside(event)) return;
				options.settings().onFocusOutside?.(event);
				if (!event.defaultPrevented) dismissOutside();
			};

			document.addEventListener("keydown", keydown);
			document.addEventListener("pointerdown", press, true);
			document.addEventListener("focusin", focus);
			return () => {
				document.removeEventListener("keydown", keydown);
				document.removeEventListener("pointerdown", press, true);
				document.removeEventListener("focusin", focus);
				selection?.();
			};
		}

		// The back gesture of a phone, for example, asks to close without a key.
		const cancel = (event: Event) => {
			event.preventDefault();
			if (layer.escape() !== "ignore") layer.close("escape");
		};
		// A form with `method="dialog"` closes the element itself.
		const closed = () => {
			if (!element.open && dialog.open) dialog.setOpen(false, "native");
		};
		// A press on the backdrop would move the focus to the dialog itself, also
		// when the press does not close it.
		const holdFocus = (event: MouseEvent) => {
			if (modal && event.target === element && pressedOutside(event)) event.preventDefault();
		};
		element.addEventListener("cancel", cancel);
		element.addEventListener("close", closed);
		element.addEventListener("mousedown", holdFocus);

		/** Calls `done` after the transitions of this change, unless another one started. */
		function settled(current: number, done: () => void) {
			requestAnimationFrame(async () => {
				await Promise.allSettled(element.getAnimations().map((animation) => animation.finished));
				if (current === generation) done();
			});
		}

		function leave() {
			unlisten?.();
			unlisten = undefined;
			const index = layers.indexOf(layer);
			if (index >= 0) layers.splice(index, 1);
			unnest?.();
			unnest = undefined;
		}

		async function show() {
			const current = ++generation;
			options.setLingering(true);
			options.setPhase("starting");
			if (!element.open) {
				modal = dialog.modal;
				options.setModal(modal);
				before = document.activeElement as HTMLElement | null;
				if (modal) element.showModal();
				else element.show();
			}
			leave();
			unlisten = listen();
			layers.push(layer);
			unnest = dialog.outer?.addNested();
			if (options.settings().preventScroll ?? modal) unlock ??= lockScroll();

			// The content is rendered after this.
			await tick();
			if (current !== generation) return;
			if (!element.getAttribute("aria-label") && !element.getAttribute("aria-labelledby")) {
				throw new Error("DialogContent needs a DialogTitle or an aria-label.");
			}

			const event = new Event("openautofocus", { cancelable: true });
			options.settings().onOpenAutoFocus?.(event);
			if (!event.defaultPrevented) {
				const target =
					options.settings().initialFocus?.() ??
					element.querySelector<HTMLElement>("[autofocus]") ??
					firstTabbable(element) ??
					element;
				target.focus({ preventScroll: true });
			}

			requestAnimationFrame(() => {
				if (current !== generation) return;
				options.setPhase(undefined);
				settled(current, () => dialog.completed(true));
			});
		}

		/** Closes the element and gives the focus back. */
		function finish() {
			const settings = options.settings();
			const active = document.activeElement;
			// The user may have moved on already, past a dialog that is not modal.
			const held = !active || active === document.body || element.contains(active);
			if (element.open) element.close();

			if (held && settings.restoreFocus) {
				const event = new Event("closeautofocus", { cancelable: true });
				settings.onCloseAutoFocus?.(event);
				if (!event.defaultPrevented) {
					const target = [settings.returnFocus?.(), dialog.trigger, before].find(
						(candidate) => candidate?.isConnected && candidate !== document.body
					);
					target?.focus({ preventScroll: true });
				}
			} else if (held) {
				// `close()` gives the focus back on its own.
				(document.activeElement as HTMLElement | null)?.blur();
			}

			const release = unlock;
			unlock = undefined;
			if (release && settings.restoreScrollDelay > 0) setTimeout(release, settings.restoreScrollDelay);
			else release?.();
		}

		function hide() {
			const current = ++generation;
			leave();
			options.setPhase("ending");
			const done = () => {
				finish();
				options.setPhase(undefined);
				options.setLingering(false);
				dialog.completed(false);
			};
			if (element.open) settled(current, done);
			else done();
		}

		// An effect, because showing a dialog, moving the focus and listening on
		// the document are outside Svelte, and `open` can be set by the consumer.
		let wasOpen = false;
		$effect(() => {
			const open = dialog.open;
			untrack(() => {
				dialog.synchronize();
				if (open) void show();
				else if (wasOpen) hide();
				wasOpen = open;
			});
		});

		return () => {
			generation++;
			element.removeEventListener("cancel", cancel);
			element.removeEventListener("close", closed);
			element.removeEventListener("mousedown", holdFocus);
			leave();
			if (element.open) finish();
			else unlock?.();
		};
	};
}
