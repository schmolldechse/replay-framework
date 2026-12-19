---
name: replay-viewer-design
description: Use when designing, styling or reviewing any interface of the replay viewer (replay-viewer/): layout, color, typography, spacing, icons, states, tables, charts and interface text.
---

# Replay Viewer Design

The viewer answers questions about a recording: what is in it, what happened,
when, and how certain that is. A screen is a record to read. The finding comes
first, its evidence next, controls last.

## Before changing an interface

1. Read the values in `replay-viewer/src/app.css`; they are the only source.
2. Read the matching reference:

| Working on | Read |
|---|---|
| color, type, spacing, rules, radii, shadows, icons | [references/foundations.md](references/foundations.md) |
| controls, states, tables, page layout, charts, text | [references/patterns.md](references/patterns.md) |

## Rules that always apply

| Rule | Concretely |
|---|---|
| Dark only | No light values, no `prefers-color-scheme`, no theme attribute or switch. |
| Tokens only | `var(--ink)`, never `#f0efec`. A missing role is added to `app.css` first. |
| Three planes | `surface-sunken` for wells, `surface-page` for the page, `surface-raised` for panels and overlays. Nothing is nested more than one panel deep. |
| Rules before boxes | Separate with a 1px `--line` and spacing. A panel needs a reason: it groups content that scrolls, collapses or is acted on as one. |
| Two signals | Every state is color plus icon, text, weight, shape or position. |
| Numbers | Right-aligned, `tabular-nums`, always with a unit. |
| Machine values | Ids, checksums, packet names, offsets, bytes, file names: IBM Plex Mono, and copyable in full. |
| No decoration | No gradients, glass, glow, neon, hero areas, KPI-card landing pages, hover lifts or looping animation. |

## Review checklist

- [ ] No raw color, font name or radius outside `app.css`.
- [ ] Keyboard reaches every action in reading order; focus is visible.
- [ ] Text 4.5 : 1, control boundaries and state marks 3 : 1.
- [ ] Usable at 320px width and at 200% text size without sideways page scroll.
- [ ] Loading, empty, error and disabled states exist and say what to do.
- [ ] Longest realistic value (a 36-character id, a packet name such as
      `minecraft:level_chunk_with_light`) does not break the layout.
- [ ] Animations stop with `prefers-reduced-motion`.
