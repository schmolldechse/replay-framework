import { untrack } from "svelte";
import type { Attachment } from "svelte/attachments";
import { swipeOffset, type Swipe } from "./helpers.ts";
import type { ToastSwipeDirection } from "./types.ts";

export interface TimeState {
	duration: number | null;
	revision: number;
	paused: boolean;
}

/** Dismisses the toast when its time is up and draws the time that is left. */
export function countdown(read: () => TimeState, expire: () => void): Attachment<HTMLElement> {
	return (element) => {
		let remaining = 0;
		let started: string | undefined;
		let line: Animation | undefined;

		// An effect, because timers and animations are outside Svelte.
		$effect(() => {
			const { duration, revision, paused } = read();
			if (started !== `${revision}/${duration}`) {
				started = `${revision}/${duration}`;
				remaining = duration ?? 0;
				line?.cancel();
				line = undefined;
				if (duration !== null && !matchMedia("(prefers-reduced-motion: reduce)").matches) {
					line = element.animate([{ transform: "scaleX(1)" }, { transform: "scaleX(0)" }], {
						duration,
						fill: "forwards",
						pseudoElement: "::after"
					});
					line.pause();
				}
			}
			if (duration === null || paused) return;

			if (line) {
				line.currentTime = duration - remaining;
				line.play();
			}
			const since = performance.now();
			const timer = setTimeout(() => untrack(expire), remaining);
			return () => {
				clearTimeout(timer);
				line?.pause();
				remaining = Math.max(0, remaining - (performance.now() - since));
			};
		});

		return () => line?.cancel();
	};
}

/** Reports the height the toast has on its own, also while the stack clips it. */
export function measure(report: (height: number | undefined) => void): Attachment<HTMLElement> {
	return (element) => {
		const content = element.firstElementChild as HTMLElement | null;
		const read = () => {
			const own = element.offsetHeight - element.clientHeight;
			const height = content ? content.offsetHeight + own : element.offsetHeight;
			// A toast that is not displayed has no height to report.
			if (height > own) untrack(() => report(height));
		};
		const observer = new ResizeObserver(read);
		observer.observe(content ?? element);
		read();
		return () => {
			observer.disconnect();
			untrack(() => report(undefined));
		};
	};
}

/** Calls `leave` once the toast has faded out. */
export function departure(
	ending: () => boolean,
	passFocus: (element: HTMLElement) => void,
	leave: () => void
): Attachment<HTMLElement> {
	return (element) => {
		// An effect, because the transitions it waits for are outside Svelte.
		$effect(() => {
			if (!ending()) return;
			let current = true;
			untrack(() => passFocus(element));
			const fading = element.getAnimations().filter((animation) => animation instanceof CSSTransition);
			void Promise.allSettled(fading.map((animation) => animation.finished)).then(() => {
				if (current && ending()) leave();
			});
			return () => (current = false);
		});
	};
}

const THRESHOLD = 40;
const CONTROLS = "a[href], button, input, select, textarea, [data-swipe-ignore]";

export function swipeable(
	directions: () => ToastSwipeDirection[],
	change: (swipe: Swipe | undefined) => void,
	dismiss: () => void
): Attachment<HTMLElement> {
	return (element) => {
		let start: { x: number; y: number } | undefined;
		let swipe: Swipe | undefined;

		const down = (event: PointerEvent) => {
			if (event.button !== 0 || (event.target as Element).closest(CONTROLS) || !directions().length) return;
			start = { x: event.clientX, y: event.clientY };
		};
		const move = (event: PointerEvent) => {
			if (!start) return;
			const next = swipeOffset(event.clientX - start.x, event.clientY - start.y, directions());
			// A click that trembles is not a swipe.
			if (!swipe && Math.hypot(next.x, next.y) < 4) return;
			if (!swipe) element.setPointerCapture(event.pointerId);
			swipe = next;
			change(swipe);
		};
		const end = (event: PointerEvent) => {
			const far = swipe && Math.hypot(swipe.x, swipe.y) >= THRESHOLD;
			start = undefined;
			if (!swipe) return;
			swipe = undefined;
			if (far && event.type === "pointerup") dismiss();
			else change(undefined);
		};

		element.addEventListener("pointerdown", down);
		element.addEventListener("pointermove", move);
		element.addEventListener("pointerup", end);
		element.addEventListener("pointercancel", end);
		return () => {
			element.removeEventListener("pointerdown", down);
			element.removeEventListener("pointermove", move);
			element.removeEventListener("pointerup", end);
			element.removeEventListener("pointercancel", end);
		};
	};
}
