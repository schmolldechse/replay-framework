# Code templates

## Single component

```svelte
<script lang="ts">
	import type { Snippet } from "svelte";
	import type { HTMLAttributes } from "svelte/elements";

	type BadgeVariant = "neutral" | "success";

	interface BadgeProps extends Omit<HTMLAttributes<HTMLSpanElement>, "children"> {
		variant?: BadgeVariant;
		children: Snippet;
		ref?: HTMLSpanElement | null;
	}

	let { variant = "neutral", children, ref = $bindable(null), class: className, ...restProps }: BadgeProps = $props();
</script>

<span {...restProps} bind:this={ref} class={["badge", className]} data-component="badge" data-variant={variant}>
	{@render children()}
</span>

<style>
	.badge {
		display: inline-flex;
		border: 1px solid var(--line);
		border-radius: 999px;
		padding: 2px 8px;
		font-size: 0.75rem;
		font-weight: 600;
	}

	.badge[data-variant="success"] {
		color: var(--healthy-text);
	}
</style>
```

## Context

`tabs-context.svelte.ts`. The key is private; the getter names the part that
was used wrongly.

```ts
import { getContext, setContext } from "svelte";

export interface TabsContext {
	readonly value: string | undefined;
	select(value: string): void;
}

const TABS_CONTEXT_KEY = Symbol("ReplayViewerTabs");

export function setTabsContext(context: TabsContext): void {
	setContext(TABS_CONTEXT_KEY, context);
}

export function getTabsContext(part: string): TabsContext {
	const context = getContext<TabsContext | undefined>(TABS_CONTEXT_KEY);
	if (!context) throw new Error(`${part} must be rendered inside TabsRoot.`);
	return context;
}
```

## Root of a family

State reaches children through getters, so they stay reactive without copies.

```svelte
<script lang="ts">
	import { setTabsContext } from "./tabs-context.svelte.ts";
	import type { TabsRootProps } from "./types.ts";

	let { value = $bindable(), onValueChange, children, ref = $bindable(null), class: className, ...restProps }: TabsRootProps =
		$props();

	setTabsContext({
		get value() {
			return value;
		},
		select(next) {
			if (next === value) return;
			value = next;
			onValueChange?.(next);
		}
	});
</script>

<div {...restProps} bind:this={ref} class={["tabs", className]} data-component="tabs">
	{@render children()}
</div>
```

`onValueChange` is called for changes made by the user, not when the consumer
sets `value`.

## Types

`types.ts` holds the public types. Owned attributes are removed.

```ts
import type { Snippet } from "svelte";
import type { HTMLButtonAttributes } from "svelte/elements";

export interface TabsTriggerProps extends Omit<
	HTMLButtonAttributes,
	"aria-selected" | "children" | "role" | "tabindex" | "type"
> {
	value: string;
	children: Snippet<[{ selected: boolean }]>;
	ref?: HTMLButtonElement | null;
}
```

## Barrel

`index.ts` exports the components and the types a consumer needs, nothing from
the context or attachment files.

```ts
export { default as TabsRoot } from "./TabsRoot.svelte";
export { default as TabsTrigger } from "./TabsTrigger.svelte";
export type { TabsRootProps, TabsTriggerProps } from "./types.ts";
```

## Attachment

DOM work lives in an attachment that cleans up after itself.

```ts
import type { Attachment } from "svelte/attachments";

export function dismissOnOutsidePress(dismiss: () => void): Attachment<HTMLElement> {
	return (element) => {
		const pressed = (event: PointerEvent) => {
			if (!element.contains(event.target as Node)) dismiss();
		};
		document.addEventListener("pointerdown", pressed, true);
		return () => document.removeEventListener("pointerdown", pressed, true);
	};
}
```
