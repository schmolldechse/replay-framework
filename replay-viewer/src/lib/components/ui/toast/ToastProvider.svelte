<script lang="ts">
	import { checkDuration } from "./helpers.ts";
	import { setToastProviderContext } from "./toast-context.svelte.ts";
	import { createToastController } from "./toast-controller.svelte.ts";
	import type { ToastProviderProps } from "./types.ts";

	const own = createToastController();

	let {
		controller = own,
		limit = 3,
		defaultDuration = 5000,
		pauseWhenPageHidden = true,
		label = "Notifications",
		children
	}: ToastProviderProps = $props();

	let hovered = $state(false);
	let focused = $state(false);
	let pageHidden = $state(false);
	let blocked = $state(false);

	const fallback = $derived.by(() => {
		checkDuration(defaultDuration);
		return defaultDuration;
	});

	setToastProviderContext({
		get controller() {
			return controller;
		},
		get limit() {
			return limit;
		},
		get defaultDuration() {
			return fallback;
		},
		get label() {
			return label;
		},
		get expanded() {
			return hovered || focused;
		},
		get paused() {
			return hovered || focused || blocked || (pauseWhenPageHidden && pageHidden);
		},
		setHovered: (next) => (hovered = next),
		setFocused: (next) => (focused = next),
		setPageHidden: (next) => (pageHidden = next),
		setBlocked: (next) => (blocked = next)
	});
</script>

{@render children?.()}
