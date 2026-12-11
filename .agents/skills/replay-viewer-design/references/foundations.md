# Foundations

## Color

| Token | Value | Use | Do not use for |
|---|---|---|---|
| `--surface-page` | `#0e0e10` | page background, text on accent | |
| `--surface-raised` | `#18181b` | panels, header, popovers, dialogs, toasts | page background |
| `--surface-sunken` | `#09090b` | hex view, code, skeleton base | cards |
| `--surface-hover` | white 5% | pointer over a row or quiet control | selection |
| `--surface-selected` | accent 12% | selected row, pressed toggle, highlighted option | hover |
| `--ink` | `#f0efec` | titles, values, button labels | |
| `--ink-secondary` | `#c3c2b7` | prose, field labels | |
| `--ink-muted` | `#98968f` | meta, column heads, placeholders, help text | values that matter |
| `--ink-on-accent` | `#0e0e10` | label on a filled accent | |
| `--line` | white 10% | separators, panel outline, row rules | control outlines |
| `--line-strong` | `#3a3a37` | emphasized separator, table head rule | control outlines |
| `--grid` | `#2c2c2a` | chart grid | |
| `--accent` | `#a5a0f5` | primary action, links, focus, current place | status |
| `--accent-hover` | `#bcb8f8` | hover of the above | |
| `--accent-subtle` | `#26244a` | filled accent background behind `--ink` | |
| `--accent-edge` | `#6a64bd` | outline and lower edge of an accent-filled key | text |
| `--line-control` | `#6b6a64` | outlines of controls (3.5 : 1 on page, 3.3 : 1 on raised) | separators |
| `--healthy` / `--healthy-text` | `#0ca30c` / `#3fc23f` | success: shape / text | actions |
| `--warning` | `#fab219` | needs attention | |
| `--stall` | `#ec835a` | serious: playback stalls | |
| `--failure` / `--failure-text` | `#d03b3b` / `#f08080` | failed: shape / text | `--failure` as text |
| `--track-*` | blue, orange, green, amber | GLOBAL, WORLD, STATE, BLOCK_STATE, in this order | anything but tracks |

Measured contrast on page / raised: `ink` 16.8 / 15.4, `ink-secondary`
10.8 / 9.9, `ink-muted` 6.5 / 6.0, `accent` 8.2 / 7.6, `failure-text`
7.4 / 6.8, `failure` 4.0 / 3.7, `line-strong` 1.7 / 1.6.

## Typography

Families: `--font-display` (Outfit), `--font-sans` (Source Sans 3),
`--font-mono` (IBM Plex Mono). All are served by the viewer; the content
security policy blocks font hosts.

| Role | Family | Size | Line height | Weight |
|---|---|---|---|---|
| View title `h1` | display | 1.75rem | 1.2 | 600 |
| Section `h2` | display | 1.25rem | 1.2 | 600 |
| Subsection `h3`, panel title | display | 0.9375rem | 1.3 | 600 |
| Body, control label | sans | 0.875rem | 1.5 | 400 / 600 |
| Field text | sans | 0.875rem | 1.4 | 400 |
| Meta, column head, badge | sans | 0.75rem | 1.33 | 600 |
| Machine value | mono | 0.8125rem | 1.5 | 400 / 500 |
| Large figure | display | 1.5rem | 1.2 | 600 |

- Smallest size: 0.75rem. Sizes in `rem`, never `px`.
- Prose at most 80ch (`p` has this by default).
- No uppercase headings, no letter spacing on body text, no italic for meaning.

## Spacing

4px scale: 4, 8, 12, 16, 24, 32, 48, 64.

| Between | Space |
|---|---|
| icon and label | 6px (4px in badges) |
| label, field, help, error | 4px to 8px |
| controls in a toolbar | 8px |
| table cell | 8px vertical, 12px horizontal |
| panel padding | 16px |
| sibling panels | 16px |
| sections of a view | 32px |

Siblings are spaced with `gap` on the parent, not with margins on the children.

## Rules, radii, shadows

| Thing | Value |
|---|---|
| separator, outline | 1px |
| active tab, current navigation entry | 2px |
| selected row start rule | 3px |
| focus ring | 3px `--accent`, offset 2px (set globally; only fields replace it) |
| `--radius-mark` 2px | swatches, chart marks |
| 4px | checkbox box, text placeholders |
| `--radius-control` 6px | buttons, fields, badges, rows, popovers |
| `--radius-panel` 10px | panels, dialogs |
| `--panel-shadow` | only where a rule cannot separate a panel |
| `--overlay-shadow` | popover, tooltip, dialog, toast |

## Icons

Lucide, package `@lucide/svelte`. One module per icon:

```svelte
<script lang="ts">
	import Camera from "@lucide/svelte/icons/camera";
</script>

<Camera size={16} aria-hidden="true" />
```

Never `import { Camera } from "@lucide/svelte"`: the barrel pulls every icon
into the module graph and slows the dev server and the type check.

| Context | Size |
|---|---|
| inline with 0.75rem text | 12px |
| buttons, fields, table cells, badges with body text | 16px |
| icon-only button | 18px |
| empty state | 24px |

- Stroke width stays at the default 2; color is `currentColor`.
- Next to text an icon is decorative: `aria-hidden="true"`. Alone in a control,
  the control has an `aria-label` and a tooltip with the same words.
- Search the names on <https://lucide.dev/icons>; use one name for one meaning:

| Meaning | Icon |
|---|---|
| success / info / warning / failure | `check`, `info`, `triangle-alert`, `circle-alert` |
| stall | `circle-pause` |
| close, remove | `x` |
| copy / copied | `copy`, `check` |
| sort ascending / descending / none | `arrow-up`, `arrow-down`, `arrow-up-down` |
| open list / expanded | `chevron-down` |
| collapsed | `chevron-right` |
| loading | no icon: the three ticks of [patterns.md](patterns.md#the-key) |
| search / filter | `search`, `list-filter` |

The brand mark (`src/lib/components/brand/Identity.svelte`) and chart marks are the only hand-drawn SVGs.
