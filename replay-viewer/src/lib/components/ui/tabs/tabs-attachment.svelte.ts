import type { Attachment } from "svelte/attachments";
import type { TabsEntry } from "./types.ts";

const ROOT = '[data-component="tabs"]';
const TRIGGER = '[data-component="tabs-trigger"]';
const PANEL = '[data-component="tabs-panel"]';
const TABBABLE = "a[href], button, input, select, textarea, summary, [contenteditable], [tabindex]";

/** The triggers of one list in document order. */
export function triggersOf(list: Element): HTMLButtonElement[] {
	return [...list.querySelectorAll<HTMLButtonElement>(TRIGGER)];
}

export function triggerAt(list: Element, target: EventTarget | null): HTMLButtonElement | undefined {
	return triggersOf(list).find((trigger) => trigger.contains(target as Node | null));
}

const entryOf = (trigger: HTMLButtonElement): TabsEntry => ({
	value: trigger.dataset.value ?? "",
	disabled: trigger.disabled
});

/** Reports the tabs of a list whenever they are added, removed, moved or disabled. */
export function watchTriggers(report: (tabs: TabsEntry[]) => void): Attachment<Element> {
	return (list) => {
		const read = () => report(triggersOf(list).map(entryOf));
		const observer = new MutationObserver(read);
		observer.observe(list, { subtree: true, childList: true, attributeFilter: ["disabled", "data-value"] });
		read();
		return () => observer.disconnect();
	};
}

/**
 * A panel can be reached with Tab so that its content can be read. If the
 * content starts with something focusable, Tab goes there instead.
 */
export function watchLeadingControl(report: (focusable: boolean) => void): Attachment<Element> {
	return (panel) => {
		const read = () => {
			const first = [...panel.childNodes].find(
				(node) => node instanceof Element || (node.nodeType === Node.TEXT_NODE && node.textContent?.trim())
			);
			report(
				first instanceof HTMLElement && first.matches(TABBABLE) && first.tabIndex >= 0 && !first.matches(":disabled, [hidden]")
			);
		};
		const observer = new MutationObserver(read);
		observer.observe(panel, { subtree: true, childList: true, attributeFilter: ["disabled", "hidden", "tabindex"] });
		read();
		return () => observer.disconnect();
	};
}

/** Calls `check` with the tabs and panels of this root, not of nested ones. */
export function watchComposition(check: (tabs: TabsEntry[], panels: string[]) => void): Attachment<Element> {
	return (root) => {
		const own = <Part extends HTMLElement>(selector: string) =>
			[...root.querySelectorAll<Part>(selector)].filter((part) => part.closest(ROOT) === root);
		const read = () =>
			check(
				own<HTMLButtonElement>(TRIGGER).map(entryOf),
				own<HTMLElement>(PANEL).map((panel) => panel.dataset.value ?? "")
			);
		const observer = new MutationObserver(read);
		observer.observe(root, {
			subtree: true,
			childList: true,
			attributeFilter: ["disabled", "data-value", "data-state"]
		});
		// After the whole group has been rendered.
		queueMicrotask(read);
		return () => observer.disconnect();
	};
}
