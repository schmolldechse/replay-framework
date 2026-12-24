import { untrack } from "svelte";
import type { Attachment } from "svelte/attachments";
import { placeByAnchor, type AnchorPlacement } from "./helpers.ts";
import type { ToastAlign, ToastAnchor, ToastSide } from "./types.ts";

export interface AnchorSettings {
	anchor: ToastAnchor["anchor"] | undefined;
	side: ToastSide;
	align: ToastAlign;
	sideOffset: number;
	collisionPadding: number;
}

/** Keeps a toast next to its element. */
export function placeAtElement(
	read: () => AnchorSettings,
	report: (placement: AnchorPlacement | undefined) => void
): Attachment<HTMLElement> {
	return (element) => {
		// An effect, because the position comes from the layout of the page.
		$effect(() => {
			const { anchor, ...settings } = read();
			const target = typeof anchor === "function" ? anchor() : anchor;

			const place = () =>
				untrack(() => {
					if (!target?.isConnected || !element.offsetWidth) return report(undefined);
					const view = document.documentElement;
					report(
						placeByAnchor(
							target.getBoundingClientRect(),
							{ width: element.offsetWidth, height: element.offsetHeight },
							{ width: view.clientWidth, height: view.clientHeight },
							settings
						)
					);
				});

			// Also runs once the toast gets a size.
			const observer = new ResizeObserver(place);
			observer.observe(element);
			if (target) observer.observe(target);
			addEventListener("scroll", place, { capture: true, passive: true });
			addEventListener("resize", place);
			place();
			return () => {
				observer.disconnect();
				removeEventListener("scroll", place, { capture: true });
				removeEventListener("resize", place);
			};
		});
	};
}
