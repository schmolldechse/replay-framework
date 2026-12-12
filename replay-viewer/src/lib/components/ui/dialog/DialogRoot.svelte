<script lang="ts">
	import { untrack } from "svelte";
	import { findDialogContext, setDialogContext } from "./dialog-context.svelte.ts";
	import type { DialogOpenReason, DialogRootProps } from "./types.ts";

	let { open = $bindable(false), modal = true, onOpenChange, onOpenChangeComplete, children }: DialogRootProps = $props();

	const uid = $props.id();
	const outer = findDialogContext();

	let contentId = $state(`${uid}-content`);
	let titles = $state.raw<string[]>([]);
	let descriptions = $state.raw<string[]>([]);
	let nested = $state(0);
	const triggers: HTMLElement[] = [];
	let used: HTMLElement | undefined;
	// The state the consumer already knows about.
	let reported = untrack(() => open);

	function setOpen(next: boolean, reason: DialogOpenReason) {
		if (next === open) return;
		open = next;
		reported = next;
		onOpenChange?.(next, reason);
	}

	// Both lists are read untracked, because attachments call these.
	function addTitle(id: string) {
		titles = [...untrack(() => titles), id];
		return () => (titles = untrack(() => titles).filter((other) => other !== id));
	}

	function addDescription(id: string) {
		descriptions = [...untrack(() => descriptions), id];
		return () => (descriptions = untrack(() => descriptions).filter((other) => other !== id));
	}

	setDialogContext({
		get open() {
			return open;
		},
		get modal() {
			return modal;
		},
		outer,
		depth: outer ? outer.depth + 1 : 0,
		get nestedCount() {
			return nested;
		},
		get contentId() {
			return contentId;
		},
		get titleId() {
			return titles.at(-1);
		},
		get descriptionId() {
			return descriptions.at(-1);
		},
		get trigger() {
			return used?.isConnected ? used : triggers.find((trigger) => trigger.isConnected);
		},
		addTrigger(element) {
			triggers.push(element);
			return () => {
				triggers.splice(triggers.indexOf(element), 1);
			};
		},
		useTrigger: (element) => (used = element),
		setContentId: (id) => (contentId = id),
		addTitle,
		addDescription,
		addNested() {
			// A dialog two levels down counts for every dialog around it.
			const release = outer?.addNested();
			nested = untrack(() => nested) + 1;
			return () => {
				nested = untrack(() => nested) - 1;
				release?.();
			};
		},
		setOpen,
		synchronize() {
			if (open === reported) return;
			reported = open;
			onOpenChange?.(open, "programmatic");
		},
		completed: (state) => onOpenChangeComplete?.(state)
	});
</script>

{@render children()}
