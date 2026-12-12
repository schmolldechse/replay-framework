# Patterns

## Identity

- Logo, wordmark "Replay" and area. In one line: wordmark, a slanted rule in
  `--line-control`, the area in `--accent`. In two lines: the wordmark small in
  `--ink-muted` above the area in `--ink`.
- Beside two lines the mark grows: it reaches from the cap height of the
  wordmark to the baseline of the area.
- Under the pointer and on keyboard focus the chevron of the logo moves a
  little to the left, like a rewind. Not with reduced motion.
- It is `src/lib/components/brand/Identity.svelte`, not a `ui` component:
  `<Identity area="Diagnostics" />`, without `area` on the start and error
  pages. `layout` is `auto` (stacks below 40rem), `path` or `stack`; `size`
  is `default` or `large`; `href` is `/`.

## The key

Controls that are pressed are drawn as keys of a playback device.

- A face with a 1px outline and a 3px lower edge, radius `--radius-control`.
- Pressed, the face drops by 2px and the edge shrinks to 1px. The control keeps
  its size, so nothing around it moves.
- Variants change face and edge: `primary` is filled with `--accent` and edged
  with `--accent-edge`; `secondary` is raised with `--line-control`; `critical`
  is raised with `--failure` and labelled `--failure-text`; `text` has neither
  until hovered.
- Disabled: opacity 0.45.
- Loading: three 3px ticks before the label light up one after another (0.9s,
  stepped); with reduced motion the first one stays lit.

`Button` is the reference. How other controls relate to it is decided with
their own mockups.

## The field

Controls that are written into are open frames with their name in the top line.

- A 1px `--line-control` outline, radius `--radius-control`, no fill: the field
  takes the surface it lies on.
- The `Label` (0.75rem, 600) interrupts the top line. The line is drawn in two
  pieces around it; nothing is painted behind the label.
- The frame is 36px high like a button and the label reaches 8px above it, so
  in a row a field and a button align at the bottom.
- Hover: line `--ink-secondary`. Focus: line and label `--accent`, line 2px.
  Fields do not get the global focus ring.
- Invalid: line `--failure`, label `--failure-text`, message below.
- Read-only: a faint line (`--ink` at 14%). Disabled: opacity 0.45.

`InputRoot` is the reference.

## The checkbox

Boxes that are ticked are open like fields, not filled and not keys.

- 18px, 1px `--line-control` outline, radius 4px, no fill. The target is 26px,
  44px with a coarse pointer.
- Checked or mixed: 2px `--accent` line, `check` or `minus` in `--accent` at
  12px with a 2.5px stroke, so the mark is stronger than the line around it.
- Invalid: `--failure` line. Read-only: a faint line, mark in `--ink`.
  Disabled: opacity 0.45, together with its `Label`.
- Focus is the global focus ring.

`CheckboxRoot` is the reference.

## Toggle group

A row of keys, joined like on a tape deck. Pressed keys stay down.

- Keys share their outlines; only the ends of the group are rounded
  (`--radius-control`). 36px, compact 28px, 44px with a coarse pointer.
- Released: `--surface-raised`, `--line-control`, 3px lower edge.
- Pressed: 2px lower with a 1px edge, `--accent-subtle`, `--accent-edge`,
  text in `--accent`. Height tells it apart, not color alone.
- Vertical: the same keys stacked; a pressed one only loses its edge.
- Keys that do not fit move to the next line; words are not split.
- Disabled: opacity 0.45.

`ToggleGroupRoot` and `ToggleGroupItem` are the reference.

## Tabs

Plain text standing on a line, like segments of a timeline.

- The list has a 1px `--line` rule; the selected tab a 3px `--accent` bar on
  it, 8px in from both sides. Hover shows the bar in `--line-control`.
- Text `--ink-secondary`, selected `--ink`. 36px, 44px with a coarse pointer.
- A trigger takes an icon (16px) with text, or alone with `iconOnly`.
- Vertical: line and bar run along the right side of the list.
- Tabs that do not fit scroll sideways; the focus ring sits inside the tab.

`ui/tabs/` is the reference.

## Tooltip

A light label, like a strip stuck onto the dark surface, so that it is never
taken for a control.

- `--ink` background, `--surface-page` text, 600 12px, `--radius-control`,
  at most 15rem wide.
- A 10 by 5px arrow points at the trigger; the content keeps 4px more.
- Fades over 150ms, not with reduced motion.
- One or two short lines, or a small list of values; a shortcut goes into
  `kbd`. Never a control, and never the only name of anything: it does not
  exist on touch screens.

`ui/tooltip/` is the reference.

## Select

A field like the input, whose list floats under it.

- The same open frame with the name in the top line, and a chevron that turns
  while the list is open. Without a label the line is closed.
- The list is a `--surface-raised` panel with a `--line-control` outline and
  `--overlay-shadow`, 4px away, at least as wide as the field, at most 18rem
  high.
- Options are 32px, 44px with a coarse pointer. The highlighted one has a
  faint fill, the selected one an `--accent` check at its end.
- Group names are 12px `--ink-muted`; a 1px rule separates groups.

`ui/select/` is the reference.

## Combobox

The field of the input around flat tokens and a text to type into.

- The same open frame with the name in the top line. An icon before the tokens
  says what is searched. The field grows by a line when the tokens need it.
- A token is `--accent-subtle`, `--radius-control`, 12px mono, with an `x`.
  Read-only, it has none.
- The list is that of the Select: raised, highlighted option with a faint fill,
  an `--accent` check at the end of a chosen one. "No type matches." stands in
  it when nothing does.

`ui/combobox/` is the reference.

## Slider

Playheads on a track, like the position under a table.

- A 4px track in `--ink` at 14%, the chosen stretch in `--accent`.
- A thumb is a 6 by 16px `--ink` bar with a much wider target, a little larger
  under the pointer and while held.
- Its value stands above it on the light strip of the tooltip, only while it is
  held or focused.
- Ticks are 4px `--line-control` marks below the track, their values 12px mono
  in `--ink-muted`.

`ui/slider/` is the reference.

## Dialog

Three zones: a head, a body and a bar of actions.

- A `--surface-raised` panel with a `--line-strong` outline, `--radius-panel`
  and `--overlay-shadow`; the backdrop is `--surface-page` at 80%.
- The head is 52px with the title in the display face, a cross at its end and a
  rule below.
- The body scrolls; head and actions stay.
- The actions sit at the end of a `--surface-page` bar, the main one last.
- Widths: 20rem, 28rem, 40rem or the viewport, never closer than 12px to it.
- A dialog behind a nested one steps back to 96%.

`ui/dialog/` is the reference.

## Toast

A card whose lower edge is its time.

- A `--surface-raised` card with a `--line-strong` outline, `--radius-panel` and
  `--overlay-shadow`; 360px wide, 16px from the corner.
- An icon in the status color, then title and description, then the cross.
- The action is a small button at the end of the title, or under a description.
- The 3px lower edge is in the status color: it runs out like a playback
  position, stands when the toast stays, and moves while loading.
- At most three are stacked, each 10px behind the next; hover or focus spreads
  them.

`ui/toast/` is the reference.

## Pagination

- Page numbers without outlines, 36px, 44px with a coarse pointer. The current
  one lies on `--surface-selected` in `--accent-hover`.
- The track below shows the position: `--accent` up to a 6 by 14px `--ink`
  playhead. While it is dragged, the page stands above it.
- Without a playhead the track is a 3px line filled up to the current page.
- Under a table the track is its lower edge over the full width, with a block
  like a scrollbar's.
- When the numbers do not fit, `5 / 24` stands in their place.

## Quiet parts

| Part | Look |
|---|---|
| `Separator` | a 1px `--line` rule; vertical, it is as high as its row |
| `Badge` | the status color as text on 13% of itself, radius `--radius-control`, 12px icon; `neutral` and `info` in `--ink-secondary` |
| `Skeleton` | `--ink` at 9%, pulsing to 0.4 opacity in 1.6s; still with reduced motion |

## Controls

| Property | Value |
|---|---|
| height | 36px; small 28px; large 44px; at least 44px under `@media (pointer: coarse)` |
| horizontal padding | 14px; small 10px; large 18px |
| outline | 1px `--line-control` |
| radius | `--radius-control` |
| background | `--surface-raised`; fields have none |

Only one primary button per region. Order in a row: cancel, then the action.

## States

| State | Look | Markup |
|---|---|---|
| hover | background `--surface-hover` or outline `--ink-muted`; no movement | |
| focus | global focus ring; fields color their frame instead | `:focus-visible` |
| pressed / on | `--surface-selected`, weight 600 | `aria-pressed` |
| selected | `--surface-selected` and 3px `--accent` start rule | `aria-selected` / `aria-pressed` |
| current page | 2px rule and weight 600 | `aria-current="page"` |
| disabled | opacity 0.45, `cursor: not-allowed` | `disabled` |
| read-only | `--surface-sunken`; fields get a faint line | `readonly` |
| invalid | `--failure` outline, `circle-alert` and a message | `aria-invalid`, `aria-describedby` |
| busy | the three ticks and a label such as "Saving"; stays focusable | `aria-busy`, `aria-disabled` |

Transitions: 150ms `ease` on color, background, outline and opacity. Nothing
else moves, except the face of a pressed key, the loading ticks and the
skeleton pulse (1.6s).

## Feedback: where a message goes

| Situation | Use |
|---|---|
| a field is wrong | error text under the field |
| a view or panel cannot show its content | message in place of the content, with the next step |
| an action finished or failed and the screen stays | toast |
| something that cannot be undone needs a decision | dialog |
| content is on its way | skeleton in the shape of the content |
| nothing to show | one sentence, at most one action |

An error is never only a toast if the user must read it to continue.

## Page layout

Every page stands in `AppShell` (`src/lib/components/shell/`):

- Header: flat, `--surface-raised`, 1px bottom rule, 56px; the identity left;
  right of it what is open (`ShellFile`: mono, shortened, whole in a tooltip,
  copied by a press), its state (`ShellStatus`) and the actions
  (`ShellAction`).
- Views: a second row of links with icons, marked like tabs. It stays at the
  top while the page scrolls; without views the header stays.
- Below 640px the views share the width, icon above word; actions are icons;
  with views the state is its icon, without views what is open has a line of
  its own under the header.
- Below 360px, with views, only the copy mark is left of the file. The
  identity never shrinks.
- Content column: at most 80rem, 105rem for the packet inspector, 16px gutter
  (24px from 640px).
- View order: title and source line, finding, detail, raw data.
- Breakpoints: 640px (one column below), 1024px (side panels beside content).

## Report views

Each view is its own `+page.svelte` under `src/routes/report/[id=report]/`; the
layout there provides `ReportFrame` and the report through context. The opened
files use the same pages at `/files` (`reroute` in `src/hooks.ts`).

The overview answers in this order: one sentence on whether the replay is in
order (start rule and icon in the state's color), the findings, a ruled row of
figures (no cards), the tracks, then compatibility, origin and limits as
description lists.

The timeline answers where the load peaks and whether the server kept up: one
sentence, the bursts as buttons that zoom to them, then the load and the tick
time on the same stretch, with the 50 ms budget as a dashed `--warning` line.

The segments view answers which segments make playing or seeking expensive: one
sentence with the thresholds under it, a lane per track on the replay's time
axis (state tracks share one, outliers in `--stall`), then every segment in a
`DataTable`. A segment in a lane marks its row (`markedRowId`). Only what is
over a threshold is marked; the rest has no "OK" state. On a phone the table
keeps the segment, the peak per tick and the decode time.

The packets view answers what the recording consists of and what makes it
large: one sentence naming the type with the most bytes and the one that comes
most often, then how count and bytes divide, as two bars in greys, then every
type in a `DataTable` with both measures side by side and the average size. No
color per type: pointing or clicking marks one type with `--accent` in both
bars and its row. The track select sits in the table's toolbar and applies to
the whole view.

The playback view answers whether a session kept up and where it was held up:
one sentence on the stalls, the position with what was buffered, then the way of
the data as four stations (storage, decoding, buffer, sending), each with one
figure and its values. Only a station that holds playback up is marked in
`--stall`. From 60rem the stations run across, below it down the page.

## Packet inspector

`src/routes/inspect/[session=session]/+page.svelte`, in the wide content column.

- The filter is one searched field of packet types, with the track and the
  stretch of the recording as keys beside it. Every change applies at once.
  The track key opens a list, the time key a popover with a two-thumb slider,
  both positions to type and quick choices.
- The packets are a log in one panel, a `VirtualList` that loads on while one
  scrolls. A press on a row unfolds the packet under it, a second one folds it;
  the arrow keys walk the log. On a phone the log keeps time, packet and size.
- A value of a packet is copied by a press on it. It looks like text, with a
  fill under the pointer and a shared tooltip; there is no copy button beside
  it. "Copy as JSON" copies the whole packet.
- An ended session keeps what was loaded, under a banner with a `--warning`
  start rule.


`src/routes/+page.svelte`: the logo and "Replay" centered, one heading, one sentence, the two
actions and the kinds of file it opens. A failure stands above the actions with
a `--failure` start rule. The key of an encrypted report is asked for in place
of the actions, not in a dialog. Files can be dropped anywhere; the sentence for
a coarse pointer does not mention dropping. It is the only centered page.

## Lists that load on

A long list that has no end in sight (the packets of a recording) is a
`VirtualList` in a panel of its own height, and it loads the next part by itself
when its end comes near. Nothing below the rows takes room for it.

- The state is the last line of the list and scrolls with it; there is no bar
  under the list.
- While more is on its way, three skeleton rows in the shape of a row stand in
  its place. There is no text and no Stop key.
- Only what needs a word or a press gets a line: a pause (what was searched, and
  "Search further"), a failure (the message and "Try again"), the end ("N
  packets, end of the track.") and a full list. In between it says how many it
  holds and how far it reads.
- A pause or a failure never loads again by itself; the key does.

## Metadata editor

`src/routes/edit/[session=session]/+page.svelte`, in the wide content column.

- The form is a list of fields divided by rules. A changed field has an accent
  start rule and the chip "changed"; a changed part of a tree has an accent
  name.
- A value with parts unfolds in place, indented along a rule. A folded part
  says its type and a short summary. Booleans are the two keys `true` and
  `false`, never a switch.
- The save bar sticks to the lower edge of the form.
- The confirmation is the one outlined panel: the command large and copyable,
  then each changed part as old and new value.
- "Show whole state" writes each value of a revision out line by line, one entry
  to a line, with a 1px guide for every level, keys in `--ink-secondary` and
  brackets in `--ink-muted`. It does not wrap; it scrolls. A press on the value
  copies it as JSON, like every other value of the viewer, and a "Copy JSON" key
  above it does the same.
- From 56rem the confirmation and the history are a second column that stays in
  sight; below it the confirmation comes first and form and history are tabs.

## Errors

| What failed | Use |
|---|---|
| a page or a whole report | `PageError`: the status very large (without one the logo), a rule, "An error occurred", one general sentence, the way back; "Try again" from status 500 on |
| one view or panel | `ViewError`: in place of the content, a `--failure` start rule, an icon, what failed and what to do |

The general sentence is replaced only where trying later cannot help, such as a
link without its key. An unexpected server error shows the id it was logged
with.

## Tables

- A data table is one closed panel (`--line-strong`, panel radius): tools and
  the selected count at the head, rows on `--surface-page`, paging at the foot
  on `--surface-raised`, with the table edge between rows and foot. Do not put
  it into another framed card.
- The line that counts the selected rows is always there, so that selecting a
  first row moves nothing.
- Head: 0.75rem, 600, `--ink-muted`, bottom rule `--line-strong`, sticky inside
  its scroll region.
- Rows: 1px `--line`, no zebra stripes, hover `--surface-hover`.
- Text left, numbers right; the head aligns like its column.
- Missing value: `-` in `--ink-muted`, never `0` or an empty cell.
- Sortable heads are buttons with an arrow icon; `aria-sort` on the `th`. The
  icon is 12px and raised by 1px, so that it sits on the capitals.
- A data table with one page shows no track and no page buttons, only the number
  of rows.
- A list of many rows is a `VirtualList` (see "Lists that load on"); a data table
  pages instead.
- A table scrolls sideways in a focusable, named region; the page does not.

## Numbers and time

| Value | Format | Helper in `src/lib/format.ts` |
|---|---|---|
| position in a replay | `1:03.250` | `clock` |
| duration | `3 min 26 s`, `1.05 s` | `duration` |
| size | `86.5 MiB` | `bytes` |
| instant | `2026-11-29 17:30:26 UTC` | `dateTime` |

## Charts

- Neutral axes, `--grid` lines, units in the axis title.
- Label series on the data; a legend only when labels cannot fit.
- Track colors always come with the track name.
- Every chart has a table or sentence with the same numbers.
- Charts are LayerChart (`AreaChart`, `LineChart`; docs at layerchart.com/docs).
  Charts over the same axis go into one `ChartGroup` for a shared pointer. Zoom
  is state of the page that filters the data of every chart; a brush only sets
  it, and is off with a coarse pointer, where a drag must scroll.

## Interface text

The viewer's interface is English.

| Do | Don't |
|---|---|
| name the object: "Download report" | "Submit", "OK" |
| say what happened and what to do: "The report has expired. Publish it again with /replay report." | "Something went wrong" |
| sentence case | Title Case, UPPERCASE |
| "Connecting to the server" | "Please wait..." |
