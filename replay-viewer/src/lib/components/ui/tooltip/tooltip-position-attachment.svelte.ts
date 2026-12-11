import type { Attachment } from "svelte/attachments";
import { computePlacement, type Placement, type PlacementOptions, type Rect } from "./helpers.ts";
import type { TooltipMeasurable, TooltipPositionStrategy, TooltipUpdateStrategy } from "./types.ts";

export interface PositionInput extends PlacementOptions {
	anchor: string | TooltipMeasurable | null | undefined;
	boundary: Element | null | undefined;
	strategy: TooltipPositionStrategy;
	update: TooltipUpdateStrategy;
}

function boundaryRect(boundary: Element | null | undefined): Rect {
	const page = document.documentElement;
	const view = { x: 0, y: 0, width: page.clientWidth, height: page.clientHeight };
	if (!boundary) return view;
	const own = boundary.getBoundingClientRect();
	const x = Math.max(view.x, own.x);
	const y = Math.max(view.y, own.y);
	return {
		x,
		y,
		width: Math.min(view.width, own.right) - x,
		height: Math.min(view.height, own.bottom) - y
	};
}

/** Keeps the element next to its anchor and reports where that is. */
export function position(read: () => PositionInput, report: (placement: Placement) => void): Attachment<HTMLElement> {
	return (element) => {
		// An effect, because it measures the document and follows scrolling.
		$effect(() => {
			const input = read();
			const anchor = typeof input.anchor === "string" ? document.querySelector(input.anchor) : input.anchor;
			if (!anchor) return;

			const place = () => {
				const placement = computePlacement(
					anchor.getBoundingClientRect(),
					{ width: element.offsetWidth, height: element.offsetHeight },
					boundaryRect(input.boundary),
					input
				);
				// `absolute` in the top layer is relative to the page, not the viewport.
				if (input.strategy === "absolute") {
					placement.x += window.scrollX;
					placement.y += window.scrollY;
				}
				report(placement);
			};

			const observer = new ResizeObserver(place);
			observer.observe(element);
			if (anchor instanceof Element) observer.observe(anchor);
			window.addEventListener("scroll", place, true);
			window.addEventListener("resize", place);

			let frame = 0;
			if (input.update === "always") {
				const loop = () => {
					place();
					frame = requestAnimationFrame(loop);
				};
				frame = requestAnimationFrame(loop);
			}
			// After the effects of this change, so that a popover is already shown.
			queueMicrotask(place);

			return () => {
				observer.disconnect();
				window.removeEventListener("scroll", place, true);
				window.removeEventListener("resize", place);
				cancelAnimationFrame(frame);
			};
		});
	};
}
