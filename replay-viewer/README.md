# replay-viewer

The diagnostics viewer: a static web page that shows a replay report and a
playback session as charts and tables. It runs entirely in the browser;
files it opens are never uploaded. The [Viewer](../docs/diagnostics.md#viewer)
section of the diagnostics specification describes where it is going.

## What it opens

| File | Made by | Views |
|---|---|---|
| `report.json` | `ReplayAnalyzer` and `ReplayReportCodec` in `replay-analysis` | Overview, Timeline, Segments, Packets |
| session dump | `/replay debug dump` of the example plugin (`plugins/ReplayExample/diagnostics/<session>.json`) | Playback |

Drop one or both on the page, or use **Choose files**. **Open example**
loads the reference recording of #16 from `src/fixtures/`, with the player
name and the UUIDs replaced.

## Develop

Requires [Bun](https://bun.sh) 1.3 or later; Node is not used.

```
bun install
bun run dev       # http://localhost:5173
bun run check     # svelte-check, warnings fail
bun test          # loading and analysis, run on the fixtures
bun run build     # static site in dist/
```

`bunfig.toml` installs only package versions that have been public for a
week, so a compromised release has time to be noticed and pulled.

## Layout

| Path | Content |
|---|---|
| `src/lib/model.ts` | the two documents as TypeScript types, field by field as the server writes them |
| `src/lib/load.ts` | recognises and checks a file; refuses other documents and newer schemas with the reason |
| `src/lib/documents.ts`, `src/lib/shape.ts` | the shape of both documents; every field a view reads is checked, and the first one missing or wrong is named |
| `src/lib/analysis.ts` | totals per track kind, the stacked timeline, bursts, segment outliers, packet histograms |
| `src/lib/format.ts` | durations, sizes and counts |
| `src/components/` | logo, card, stat tile, sortable table, legend, status, drop zone |
| `src/views/` | one component per view |
| `src/app.css` | theme (light and dark) and the track colors |

The track colors keep this order everywhere: `GLOBAL` blue, `WORLD` orange,
`STATE` aqua, `BLOCK_STATE` yellow. A status (healthy, warning, stall,
failure) always shows its icon and a label.

## When a document changes

The types in `src/lib/model.ts` follow the Java records. A new field is
added there and, where a view reads it, to `src/lib/documents.ts` and the
view. A change that breaks readers
raises the document's `schema`; `SUPPORTED_SCHEMA` in `src/lib/load.ts`
moves with it once the viewer reads the new version. Regenerate
`src/fixtures/report.json` from a real replay when the report changes, and
replace player names and UUIDs before committing it.
