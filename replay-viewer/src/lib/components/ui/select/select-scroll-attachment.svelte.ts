import type { Attachment } from "svelte/attachments";

/** Pixels per step, a quarter of an item. */
const STEP = 8;

/** Scrolls the list while the pointer rests on the element. */
export function autoScroll(
	direction: 1 | -1,
	list: () => HTMLElement | undefined,
	delay: (tick: number) => number
): Attachment<HTMLElement> {
	return (element) => {
		let timer: ReturnType<typeof setTimeout> | undefined;

		const stop = () => {
			clearTimeout(timer);
			timer = undefined;
		};
		const step = (tick: number) => {
			timer = setTimeout(() => {
				const target = list();
				if (target) target.scrollTop += direction * STEP;
				step(tick + 1);
			}, delay(tick));
		};
		const start = () => {
			if (timer === undefined) step(0);
		};
		// A press must not move the focus off the list.
		const press = (event: Event) => event.preventDefault();

		element.addEventListener("pointerenter", start);
		element.addEventListener("pointerdown", start);
		element.addEventListener("pointerleave", stop);
		element.addEventListener("mousedown", press);
		return () => {
			stop();
			element.removeEventListener("pointerenter", start);
			element.removeEventListener("pointerdown", start);
			element.removeEventListener("pointerleave", stop);
			element.removeEventListener("mousedown", press);
		};
	};
}
