---
name: replay-viewer-ui-components
description: Use when creating, changing or reviewing a reusable UI component of the replay viewer (anything in replay-viewer/src/lib/components/ui) or its Storybook stories.
---

# Replay Viewer UI Components

Components in `src/lib/components/ui` are generic controls such as a button or
a select. They know nothing about replays.

**Also required:** `replay-viewer-design` for every visual decision.

## References

| Read | For |
|---|---|
| [references/components.md](references/components.md) | the components, their parts, props, `data-*` and keyboard behavior |
| [references/code.md](references/code.md) | templates for a component, a family, context, types and attachments |
| [references/storybook.md](references/storybook.md) | Storybook setup and how to write stories |

## What belongs in `ui`

| In `ui` | Not in `ui` |
|---|---|
| takes content through snippets and values through props | imports a report, packet or session type |
| works in any application | knows a route, calls a remote function or the relay |
| `Button`, `Select`, `Table` | `StatTile`, `PacketList`, `HexView`, `DropZone`, `Legend` |

What carries the viewer's identity is in `src/lib/components/brand` instead, and
the frame of the pages in `src/lib/components/shell`.

A new component is added only when `components.md` lists it. Anything else is
proposed first.

## No third-party components

Every component is written here. No `bits-ui`, `melt-ui`, `shadcn-svelte`,
`floating-ui`, focus-trap or toast libraries. The only package a component
imports besides Svelte is `@lucide/svelte`, one icon module at a time:

```ts
import Camera from "@lucide/svelte/icons/camera";   // correct
import { Camera } from "@lucide/svelte";            // forbidden
```

## Own visual design

The models give behavior and API, never the look. Shapes, surfaces, states and
motion are designed for this viewer. Do not carry over markup styling, class
recipes or visual details from the archive or from Bits UI.

Before a component is implemented:

1. Propose its API and files.
2. Show at least three distinct designs as a mockup with the real tokens and
   fonts, covering variants, sizes and states, and recommend one.
3. Wait for approval. Record the chosen design in `replay-viewer-design`.

## Behavior and API models

Two sources serve as models:

1. **Implementation:** `schmolldechse/archive`,
   `frontend/src/lib/components/ui/`. Read the matching component completely
   before writing ours, for its behavior and structure, not its styles.
2. **API and function set:** the Bits UI documentation of the component
   (`https://bits-ui.com/docs/components/<name>/llms.txt`).

## Complete, not just sufficient

A component offers everything that either model offers, even if no view uses it
yet. A function is never removed or postponed because it is unused. If one
cannot or should not be built, propose that first; agreed cases are listed in
`components.md` under "Replaced by the platform".

## Files

| Case | Path |
|---|---|
| one file | `src/lib/components/ui/Button.svelte` |
| root with child components | `src/lib/components/ui/select/SelectRoot.svelte`, ... |
| context | `ui/select/select-context.svelte.ts` |
| DOM behavior | `ui/select/select-attachment.svelte.ts` |
| types | `ui/select/types.ts` |
| pure helpers | `ui/select/helpers.ts` |
| barrel | `ui/select/index.ts` |

- Component files: `PascalCase.svelte`. Folders and other files: lowercase
  kebab-case.
- A page is written in its route's `+page.svelte`, not as a component that the
  route only renders. A part of a page becomes a component in
  `src/lib/components/` when it is used elsewhere or stands on its own.
- A single-file component declares its types in its `<script>`; no folder.
- A component that needs a helper, an attachment, a context or any other file
  beside it is not single-file: it gets its folder with `types.ts`,
  `helpers.ts` and `index.ts`, also when it has no child components. Helpers
  never lie loose in `ui/`.
- Components of different kinds do not share code, even if it looks alike:
  Select and Tooltip each have their own positioning in their own folder.
  Parts of one family, or components of the same kind, may share a file.
  Using another component (`DataTable` renders `Checkbox`) is composition and
  fine.
- Imports: `#lib/components/ui/Button.svelte`,
  `#lib/components/ui/select/index.ts`. SvelteKit 3 has no `$lib`.
- English everywhere: names, props, classes, `data-*` names and values, error
  messages, comments.

## Svelte rules

| Use | Never |
|---|---|
| `$props()` with a typed interface | `export let`, `$$props`, `$$restProps` |
| `$bindable()` for `value`, `checked`, `open`, `indeterminate`, `ref` | `$bindable()` on anything else |
| `$state`, `$derived`, `$derived.by` | `$:` |
| `onclick`, callback props (`onValueChange`) | `on:click`, `createEventDispatcher` |
| `Snippet` and `{@render ...}` | `<slot>` |
| `{@attach ...}` | `use:` actions, `onMount` to reach an element |
| `$props.id()` for ids | counters, `Math.random()` |

**`$effect`** is allowed only to drive something outside Svelte that has no
event or attachment for it (for example following an external timer), with a
cleanup function and a comment that says why nothing else works. Inside an
attachment, an effect that synchronizes the attached element (calling
`showModal()` when `open` changes) is that case. Deriving, copying or resetting
state in an effect is never allowed: use `$derived`, a callback or `{#key}`.

Browser globals (`window`, `document`) appear only in event handlers and
attachments, so that server rendering works.

## Component contract

- The native element that does the job: `button`, `a`, `input`, `dialog`,
  `table`. ARIA only where HTML has no element (listbox, tabs, tooltip).
- Every part takes its element's native attributes from `svelte/elements`,
  spreads them, and merges `class` as `class={["button", className]}`.
- Attributes that the component owns (`role`, `aria-selected`, `tabindex`) are
  removed from the props type with `Omit` and written after the spread.
- A consumer's `onclick` or `onkeydown` is still called.
- Buttons have `type="button"` unless the consumer sets another.
- Variants name a purpose (`primary`, `critical`), not a look (`purple`).
- Root elements carry `data-component="<name>"`; states appear as `data-state`,
  `data-disabled=""`, `data-variant`, `data-size`, `data-orientation`.
- Styles live in the component's `<style>`, read tokens with `var(...)` and set
  no outer margin or position. Layout belongs to the consumer.
- Rules for an element that `child` can replace are written as
  `:global([data-component="<name>"])`: scoped classes would not reach the
  consumer's element. Everything else stays scoped.
- A missing parent throws; a missing accessible name is a type error where
  TypeScript can express it.

## One component at a time

Each component is finished before the next starts:

1. Read the archive component and the Bits UI page; list what we take.
2. Write `types.ts`, then the markup and behavior, then the styles.
3. Write the stories for every capability.
4. Validate:

```
bun x @sveltejs/mcp svelte-autofixer <file> --svelte-version 5 --async
bun run check
bun run lint
bun test
bun run build:storybook
```

5. Try it in Storybook with the keyboard only, at 320px width and with reduced
   motion.
6. Commit it alone: `feat(viewer): add the Button component`.

Look up Svelte APIs with `bun x @sveltejs/mcp list-sections` and
`get-documentation`. Autofixer suggestions are either applied or answered with
a comment in the code. The one standing exception is `bind:this={ref}`: it is
how the public `ref` prop works, and the suggestion to replace it is ignored.
