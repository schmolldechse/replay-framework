import type { Attachment } from "svelte/attachments";

/**
 * Marks the navigation with `data-compact` while its pages do not fit, so that
 * the status can stand in for them. Measured, because the width needed depends
 * on how many pages are shown and how many digits they have.
 */
export const measurePagination: Attachment<HTMLElement> = (nav) => {
	const measure = () => {
		nav.removeAttribute("data-compact");
		const list = nav.querySelector<HTMLElement>('[data-component="pagination-list"]');
		if (!list || nav.dataset.orientation === "vertical") return;
		if (!list.querySelector('[data-component="pagination-status"]')) return;
		// Either squeezed by something beside it or wider than the navigation.
		if (list.scrollWidth > list.clientWidth || list.offsetWidth > nav.clientWidth) nav.setAttribute("data-compact", "");
	};

	const resized = new ResizeObserver(measure);
	resized.observe(nav);
	const changed = new MutationObserver(measure);
	changed.observe(nav, { childList: true, characterData: true, subtree: true });
	measure();

	return () => {
		resized.disconnect();
		changed.disconnect();
	};
};
