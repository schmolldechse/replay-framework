# Storybook

## Setup

Packages (dev): `storybook`, `@storybook/sveltekit` and `@storybook/addon-docs`
in version 11 (supports SvelteKit 3). Svelte CSF is part of the framework
package; `@storybook/addon-svelte-csf` must not be installed.

`.storybook/main.ts`:

```ts
import type { StorybookConfig } from "@storybook/sveltekit";

const config: StorybookConfig = {
	stories: ["../src/stories/**/*.stories.svelte"],
	addons: ["@storybook/addon-docs"],
	framework: "@storybook/sveltekit",
	core: { disableTelemetry: true }
};

export default config;
```

`.storybook/preview.ts` imports `../src/app.css`, sets `layout: "padded"` and the
dark docs theme. No theme addon: there is one theme. Telemetry stays off.

Scripts: `"storybook": "storybook dev -p 6006"`,
`"build:storybook": "storybook build"`.

## Files

- `src/stories/Button.stories.svelte`
- A story that needs more than one file: `src/stories/table/`.
- Title `Components/<Name>` for `ui`, `Brand/<Name>` for `components/brand`
  (stories in `src/stories/brand/`), `Shell/<Name>` for `components/shell`
  (stories in `src/stories/shell/`). Everything in English.

## What a story file shows

One named `Story` per group, in this order, leaving out groups that the
component does not have:

1. `Variants`
2. `Sizes`
3. `States`: default, disabled, loading, selected, open, invalid, empty,
   indeterminate, read-only
4. `Controlled`: a bound value and the value printed next to it
5. `Callbacks`: what was called, with which argument
6. `Composition`: every part and snippet together
7. `Orientation` and `Positioning`: sides, alignment, collision
8. `Keyboard`: the keys as a list, next to a component to try them on
9. `Long content`: long labels, many items, a 320px container

Every public prop and every value of a union prop appears in at least one
story. Focus is shown by tabbing, not by faking the style.

## Content

Neutral placeholders: `Label`, `Option one`, `Supporting text`,
`A very long label that has to wrap onto a second line`. No replay data, no
feature text, no `play` functions.

## Template

```svelte
<script module lang="ts">
	import { defineMeta } from "@storybook/sveltekit";
	import Button from "#lib/components/ui/Button.svelte";

	const { Story } = defineMeta({
		title: "Components/Button",
		component: Button,
		parameters: { docs: { description: { component: "Starts an action or follows a link." } } }
	});
</script>

<script lang="ts">
	let presses = $state(0);
</script>

<Story name="Variants" asChild>
	<Button variant="primary">Primary</Button>
	<Button>Secondary</Button>
</Story>

<Story name="Callbacks" asChild>
	<Button onclick={() => presses++}>Label</Button>
	<p>Pressed {presses} times</p>
</Story>
```
