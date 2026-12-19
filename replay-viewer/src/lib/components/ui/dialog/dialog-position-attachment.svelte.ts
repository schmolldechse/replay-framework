import type { Attachment } from "svelte/attachments";
import { computePlacement, type Placement, type PlacementOptions } from "./helpers.ts";

export interface PositionInput extends PlacementOptions {
	open: boolean;
	anchor: HTMLElement | undefined;
}

/** Keeps an open dialog next to its trigger; `read` returns nothing to leave it alone. */
export function position(
	read: () => PositionInput | undefined,
	place: (placement: Placement | undefined) => void
): Attachment<HTMLElement> {
	return (element) => {
		// An effect, because it measures the document and follows scrolling.
		$effect(() => {
			const input = read();
			if (!input) {
				place(undefined);
				return;
			}
			const anchor = input.anchor;
			if (!input.open || !anchor) return;

			const update = () => {
				if (!element.offsetWidth) return;
				// The height it would have without being cut down.
				const height = element.scrollHeight + element.offsetHeight - element.clientHeight;
				const viewport = { width: document.documentElement.clientWidth, height: window.innerHeight };
				place(computePlacement(anchor.getBoundingClientRect(), { width: element.offsetWidth, height }, viewport, input));
			};
			const observer = new ResizeObserver(update);
			observer.observe(element);
			observer.observe(anchor);
			window.addEventListener("resize", update);
			window.addEventListener("scroll", update, true);
			return () => {
				observer.disconnect();
				window.removeEventListener("resize", update);
				window.removeEventListener("scroll", update, true);
			};
		});
	};
}
