import type { Attachment } from "svelte/attachments";
import type { ToggleGroupEntry } from "./types.ts";

const ITEM = '[data-component="toggle-group-item"]';
const GROUP = '[data-component="toggle-group"]';

/** The group's own items in document order, without those of nested groups. */
export function itemsOf(group: Element): HTMLButtonElement[] {
	return [...group.querySelectorAll<HTMLButtonElement>(ITEM)].filter((item) => item.closest(GROUP) === group);
}

/** The item of this group that an event came from. */
export function itemAt(group: Element, target: EventTarget | null): HTMLButtonElement | undefined {
	return itemsOf(group).find((item) => item.contains(target as Node | null));
}

/**
 * Reports the items whenever they are added, removed, moved or disabled. The
 * document is the only place that knows their order.
 */
export function watchItems(report: (items: ToggleGroupEntry[]) => void): Attachment<Element> {
	return (group) => {
		const read = () => report(itemsOf(group).map((item) => ({ value: item.dataset.value ?? "", disabled: item.disabled })));
		const observer = new MutationObserver(read);
		observer.observe(group, { subtree: true, childList: true, attributeFilter: ["disabled", "data-value"] });
		read();
		return () => observer.disconnect();
	};
}
