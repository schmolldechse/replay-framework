# Components

Every component is built with its full function set, whether or not the viewer
uses all of it today. The set is everything the archive model offers plus
everything the Bits UI page (or, for Toast, the Base UI page) offers. Nothing
is dropped because it is unused; the only differences allowed are the ones in
[Replaced by the platform](#replaced-by-the-platform).

"Archive" names the model in `schmolldechse/archive`,
`frontend/src/lib/components/ui/`.

On every part, not repeated below:

- `ref` (`$bindable(null)`), `class` and the element's native attributes;
- `children`, and `child: Snippet<[{ props, ...state }]>` to render the
  consumer's own element or component with the part's attributes and handlers
  (`<TooltipTrigger>{#snippet child({ props })}<Button {...props} />{/snippet}</TooltipTrigger>`).

Build order, because later ones use earlier ones: Button, Label, Input, Checkbox, Separator,
Skeleton, Badge, Toggle Group, Tabs, Tooltip, Select, Dialog, Toast,
Pagination, Table, Combobox, Slider, VirtualList.

## Button

`Button.svelte`. Archive: `Button.svelte`. Bits UI: `button`.

| Prop | Type | Default |
|---|---|---|
| `variant` | `"primary" \| "secondary" \| "critical" \| "text"` | `"secondary"` |
| `size` | `"default" \| "small" \| "large" \| "icon"` | `"default"` |
| `href` | `string`, renders `<a>` | none |
| `type` | native | `"button"` |
| `disabled` | `boolean` | `false` |
| `loading` | `boolean` | `false` |
| `loadingLabel` | `string` | `"Loading"` |

- `data-element="button|anchor"`, `data-state="idle|loading|disabled"`.
- A loading or disabled button ignores clicks and does not submit its form.
  A loading button stays focusable (`aria-disabled`, not `disabled`).
- An inactive link has no `href` and gets `aria-disabled="true"`.
- Loading shows the ticks and `loadingLabel` (hidden on `size="icon"`), and
  sets `aria-busy`.
- `child` receives `{ props, loading, loadingLabel, disabled }`.
- `size="icon"` requires `aria-label` in the type.

## Separator

`Separator.svelte`. Archive: `Separator.svelte`. Bits UI: `separator`.

| Prop | Type | Default |
|---|---|---|
| `orientation` | `"horizontal" \| "vertical"` | `"horizontal"` |
| `decorative` | `boolean` | `true` |

Decorative: `role="none"`, `aria-hidden`. Otherwise `role="separator"` with
`aria-orientation` when vertical.

## Skeleton

`skeleton/`. Archive: `Skeleton.svelte`.

| Prop | Type | Default |
|---|---|---|
| `variant` | `"text" \| "block" \| "circle"` | `"block"` |
| `width`, `height` | `string` (a CSS length, validated) or `number` (pixels) | by variant |

A circle takes one size for both sides. Always `aria-hidden="true"`; the
surrounding region says that it is loading with `aria-busy` and a visible or
screen-reader label. The pulse stops with reduced motion.

## Badge

`Badge.svelte`. Archive: `Badge.svelte`.

| Prop | Type | Default |
|---|---|---|
| `variant` | `"neutral" \| "info" \| "success" \| "warning" \| "serious" \| "critical"` | `"neutral"` |
| `size` | `"default" \| "compact"` | `"default"` |
| `icon` | `Snippet`, replaces the variant's icon or adds one to `neutral` | none |

Every variant but `neutral` shows an icon, so color is never the only signal.
`serious` uses `--stall`; `info` uses `--ink-secondary`. Not interactive.

## Label

`Label.svelte`. Archive: no counterpart. Bits UI: `label`.

| Element | Props |
|---|---|
| `label` | `for`, `ref`, `children`, `child` |

- A double click does not select the words; a consumer's `onmousedown` still
  runs.
- It knows nothing of the controls it names: fields, checkboxes and others
  style or place it themselves.

## Input

`input/`. Archive: `input/`. Bits UI: `input`.

| Part | Element | Props |
|---|---|---|
| `InputRoot` | `div` | `id`, `disabled`, `readonly`, `required`, `invalid`, `hasDescription` |
| `InputControl` | `input` | `value` (bindable), `type`, `onValueChange`, `onFilesChange`, `dropLabel` |
| `InputTextarea` | `textarea` | `value` (bindable), `onValueChange` |
| `InputDescription` | `p` | |
| `InputError` | `p` | rendered only when invalid |

- `type`: `text`, `search`, `email`, `url`, `tel`, `password`, `number`,
  `date`, `time`, `datetime-local`, `file`.
- `file` has a drop area, lists the chosen names and calls `onFilesChange`;
  `value` and `onFilesChange` exclude each other in the type.
- `InputControl` and `InputTextarea` also work without a root.
- The name is a `Label` placed directly in the root, linked with `for` and the
  control's `id`. The root draws the top line of the frame around it.
- The root creates the ids of description and error and links them to the
  control through context. `aria-describedby` merges the consumer's ids.
- `data-state="default|invalid|disabled"`, `data-disabled`, `data-readonly`,
  `data-required`, `data-filled`, `data-dragging`,
  `data-value-kind="text|record"` (`record` uses the mono font).
- In development an attachment warns about missing parts.

## Checkbox

`checkbox/`. Archive: no counterpart. Bits UI: `checkbox`.

| Part | Props |
|---|---|
| `CheckboxRoot` | `checked` and `indeterminate` (bindable), `onCheckedChange`, `onIndeterminateChange`, `disabled`, `readonly`, `required`, `name`, `form`, `value`, `children: Snippet<[{ checked, indeterminate }]>` |
| `CheckboxGroup` | `value: string[]` (bindable), `onValueChange`, `disabled`, `readonly`, `required`, `name` |
| `CheckboxGroupLabel` | the group's accessible name |

- A `button` with `role="checkbox"` and `aria-checked="true|false|mixed"`; with
  a `name`, a hidden native input takes part in forms and `required`.
- Without `children` it draws the box with `check` or `minus`.
- A `label` with `for` or around the root names it; otherwise `aria-label`.
- In a group, `value` identifies the item and the group owns `checked`. A
  required group needs one checked item, not all of them.
- A mixed box becomes checked when pressed.
- `aria-invalid` colors the line. A `Label` right behind the box dims with it.
- Space toggles; Enter does nothing. A read-only box is focusable.
- `data-state="checked|unchecked|indeterminate"`, `data-disabled`,
  `data-readonly`.

## Toggle Group

`toggle-group/`. Archive: `toggle-group/`. Bits UI: `toggle-group`.

| Part | Props |
|---|---|
| `ToggleGroupRoot` | `type="single"\|"multiple"`, `value` (bindable), `onValueChange`, `selectionRequired`, `disabled`, `orientation`, `loop` (true), `rovingFocus` (true), `semanticRole="group"\|"toolbar"`, `size="default"\|"compact"`, `child`, `ref`, `aria-label` or `aria-labelledby` (required) |
| `ToggleGroupItem` | `value`, `disabled`, `iconOnly` (needs `aria-label`), `children: Snippet<[{ pressed: boolean }]>`, `child`, `ref` |

A single value is `string | undefined`, a multiple one `string[]` in the order
of the items. Items are buttons with `aria-pressed`, `data-state="on|off"`,
`data-value`, `data-orientation`, `data-disabled`. Arrow keys move along the
orientation (mirrored right-to-left), Home and End jump; Space and Enter toggle.
The tab stop is the last focused item, else the first pressed, else the first.

## Tabs

`tabs/`. Archive: `tabs/`. Bits UI: `tabs`.

| Part | Props |
|---|---|
| `TabsRoot` | `value` (bindable), `onValueChange`, `orientation`, `activationMode="automatic"\|"manual"`, `loop` (true), `disabled` |
| `TabsList` | `aria-label` or `aria-labelledby` (required) |
| `TabsTrigger` | `value`, `disabled`, `iconOnly` (needs `aria-label`), `children: Snippet<[{ selected: boolean }]>` |
| `TabsPanel` | `value`, `forceMount`, `children: Snippet<[{ selected: boolean }]>` |

Roles `tablist`, `tab`, `tabpanel`; only one trigger is in the tab order.
`data-state="active|inactive"`, `data-value`, `data-orientation`,
`data-disabled`. Without a usable `value` the first enabled tab is shown and
`value` stays untouched. Panels stay in the document, hidden; their content is
rendered only while shown, unless `forceMount`. A panel is a tab stop unless its
content starts with one. In development, tabs and panels that do not match are
reported in the console. Tabs switch panels; a choice that only changes what one
panel measures is a Toggle Group. The header's view links are navigation (`nav`
and `aria-current`), not tabs.

## Tooltip

`tooltip/`. Archive: no counterpart. Bits UI: `tooltip`.

| Part | Props |
|---|---|
| `TooltipProvider` | `delayDuration` (700), `skipDelayDuration` (300), `disabled`, `disableHoverableContent`, `disableCloseOnTriggerClick`, `ignoreNonKeyboardFocus` |
| `TooltipRoot` | `open` (bindable), `onOpenChange`, `onOpenChangeComplete`, `triggerId` (bindable), `tether`, the five Provider options as overrides, `children: Snippet<[{ open, payload }]>` |
| `TooltipTrigger` | `disabled`, `payload`, `tether` |
| `TooltipContent` | [floating props](#floating-content), `onEscapeKeydown`, `escapeKeydownBehavior`, `onInteractOutside`, `onFocusOutside`, `interactOutsideBehavior`, `forceMount` |
| `TooltipContentStatic` | the same without floating props; rendered in place |
| `TooltipArrow` | `width`, `height` |

- The page keeps scrolling while a tooltip is open, and a tap opens none.
- `sideOffset` defaults to `4`, which keeps the arrow clear of a focus ring.
- `createTether<Payload>()` connects triggers and a root that are not nested,
  so one tooltip serves many triggers.
- Opens on hover after the delay and at once on keyboard focus; closes on
  Escape, blur, press and when the pointer leaves trigger and content.
- `popover="manual"`, `role="tooltip"`, linked by `aria-describedby`.
- `data-state="delayed-open|instant-open|closed"`.
- Content holds no controls, and a tooltip never replaces a label.

## Select

`select/`. Archive: `select/`. Bits UI: `select`.

| Part | Props |
|---|---|
| `SelectRoot` | `type="single"\|"multiple"`, `value` (bindable), `onValueChange(value, source)`, `open` (bindable), `onOpenChange`, `onOpenChangeComplete`, `items`, `disabled`, `required`, `invalid`, `hasDescription`, `name`, `autocomplete`, `loop`, `typeahead` (true), `scrollAlignment="nearest"\|"center"`, `closeOnSelect`, `allowDeselect` |
| `SelectLabel`, `SelectDescription`, `SelectError` | |
| `SelectTrigger` | |
| `SelectValue` | `placeholder`, `children: Snippet<[SelectValueState]>` |
| `SelectContent` | [floating props](#floating-content), `matchTriggerWidth` (true), `preventScroll`, `preventOverflowTextSelection`, `dir`, `onEscapeKeydown`, `escapeKeydownBehavior`, `onInteractOutside`, `onFocusOutside`, `interactOutsideBehavior`, `forceMount` |
| `SelectContentStatic` | the same without floating props, plus `onOpenAutoFocus`, `onCloseAutoFocus`, `trapFocus` |
| `SelectViewport` | the scrolling `listbox` |
| `SelectScrollUpButton`, `SelectScrollDownButton` | `delay` |
| `SelectArrow` | `width`, `height` |
| `SelectGroup`, `SelectGroupLabel`, `SelectSeparator` | |
| `SelectItem` | `value`, `label`, `textValue`, `disabled`, `onHighlight`, `onUnhighlight`, `children: Snippet<[{ selected, highlighted, disabled }]>` |

- The list stays in the document while closed, so the trigger shows the
  labels of the options; on the server they come from `items`.
- The focus moves to the list while it is open. `trapFocus` is off by default,
  because Tab closes the list.
- A hidden native `select` carries `name`, `required`, `autocomplete` and form
  reset; `source` is `keyboard`, `pointer`, `autofill` or `reset`.

Keyboard: Enter, Space, ArrowDown and ArrowUp open; arrows, Home and End move
the highlight; typing jumps to a matching item, also while closed; Enter
selects; Escape closes and returns focus to the trigger; Tab closes. Content is
`popover="manual"`. With `name`, the value is submitted with the form. `data-state`,
`data-highlighted`, `data-selected`, `data-disabled`, `data-placeholder`,
`data-value`, `data-label`.

## Combobox

`combobox/`. Archive: no counterpart. Bits UI: `combobox`.

| Part | Props |
|---|---|
| `ComboboxRoot` | `type="single"\|"multiple"`, `value` (bindable), `onValueChange(value, source)`, `open` (bindable), `onOpenChange`, `onOpenChangeComplete`, `inputValue` (bindable), `onInputValueChange`, `items`, `disabled`, `readonly`, `required`, `invalid`, `hasDescription`, `name`, `loop`, `scrollAlignment="nearest"\|"center"`, `closeOnSelect`, `allowDeselect` (true) |
| `ComboboxLabel`, `ComboboxDescription`, `ComboboxError` | |
| `ComboboxControl` | the field around tokens, input and trigger; the list is placed under it |
| `ComboboxTokens` | the chosen values; `removeLabel`, `children: Snippet<[{ value, label, remove }]>` |
| `ComboboxInput` | `defaultValue`, `clearOnDeselect` |
| `ComboboxTrigger` | opens and closes; the chevron without content |
| `ComboboxContent`, `ComboboxContentStatic` | as of the Select, with `matchAnchorWidth` (true) |
| `ComboboxViewport` | the scrolling `listbox` |
| `ComboboxEmpty` | shown while no item is rendered |
| `ComboboxScrollUpButton`, `ComboboxScrollDownButton`, `ComboboxArrow` | as of the Select |
| `ComboboxGroup`, `ComboboxGroupHeading` | |
| `ComboboxItem` | `value`, `label`, `disabled`, `onHighlight`, `onUnhighlight`, `children: Snippet<[{ selected, highlighted, disabled }]>` |

Beyond the model: `Label`, `Description`, `Error`, `Control`, `Tokens`,
`Empty`, `readonly` and `invalid`.

- The component filters nothing: render the items that match `inputValue`. The
  list stays in the document while closed.
- The focus stays on the input (`role="combobox"`,
  `aria-activedescendant`). Typed text is dropped when the list closes; a single
  combobox then shows the label of its value.
- A multiple value keeps the order of choosing.
- With `name`, a hidden native `select` takes part in forms and `required`.
- `data-state`, `data-highlighted`, `data-selected`, `data-disabled`,
  `data-readonly`, `data-value`, `data-label`.

Keyboard: ArrowDown and ArrowUp open and move, Enter chooses, Home and End move
the caret, Escape closes and then empties the field, Alt+ArrowUp and Tab close,
Backspace in an empty field removes the last value.

## Slider

`slider/`. Archive: no counterpart. Bits UI: `slider`.

| Part | Props |
|---|---|
| `SliderRoot` | `type="single"\|"multiple"`, `value` (bindable), `onValueChange`, `onValueCommit`, `min` (0), `max` (100), `step` (1, or a list of values), `orientation`, `dir`, `disabled`, `autoSort` (true), `thumbPositioning="contain"\|"exact"`, `trackPadding`, `children: Snippet<[{ tickItems, thumbs }]>` |
| `SliderRange` | the chosen stretch; of a single value from the start |
| `SliderThumb` | `index`, `disabled`; a `slider`, name it with `aria-label` |
| `SliderThumbLabel` | `index`, `position`; the value by default, shown while the thumb is held or focused |
| `SliderTick` | `index` |
| `SliderTickLabel` | `index`, `position` |

- A press on the track brings the nearest thumb there and drags it.
- Give a value that is not a plain number an `aria-valuetext`.
- More than 500 steps get no ticks.
- `onValueCommit` follows when a drag or a key is released.
- `data-orientation`, `data-disabled`, `data-active`, `data-value`,
  `data-position`, `data-selected`, `data-bounded`, `data-edge`.

Keyboard: arrows move by a step (mirrored right to left), Page Up and Page Down
by ten, Home and End to the ends.

## Dialog

`dialog/`. Archive: `dialog/`. Bits UI: `dialog`.

| Part | Props |
|---|---|
| `DialogRoot` | `open` (bindable), `modal` (true), `onOpenChange(open, reason)`, `onOpenChangeComplete` |
| `DialogTrigger` | a `Button` and its props |
| `DialogContent` | `size="small"\|"medium"\|"large"\|"viewport"`, `position="viewport"\|"trigger"` with `side`, `align`, `sideOffset`, `collisionPadding`; `closeOnEscape`, `closeOnOutsidePointer`, `onEscapeKeydown`, `escapeKeydownBehavior`, `onInteractOutside`, `onFocusOutside`, `interactOutsideBehavior`, `initialFocus`, `returnFocus`, `restoreFocus`, `onOpenAutoFocus`, `onCloseAutoFocus`, `preventScroll`, `restoreScrollDelay`, `preventOverflowTextSelection`, `forceMount` |
| `DialogTitle` | `level` (2 to 6) |
| `DialogDescription`, `DialogActions` | |
| `DialogBody` | the scrolling part between title and actions |
| `DialogClose` | a `Button`; without content the cross in the corner |

- The native `dialog`: modal uses `showModal()` (focus stays inside, the rest
  of the page is inert, `::backdrop` is the overlay), non-modal uses `show()`.
- `reason`: `trigger`, `close`, `escape`, `outside`, `native`, `programmatic`.
- Dialogs nest: `data-nested`, `data-nested-open`, `--dialog-depth`,
  `--dialog-nested-count`. Escape closes the top one.
- `data-state="open|closed"`, `data-modal`, `data-size`, `data-position`,
  `data-side`.
- A title or an `aria-label` is required.
- The content is rendered while the dialog is open, or always with
  `forceMount`.
- The first focused element is `initialFocus`, then `autofocus`, then the first
  control that is not the cross.
- A press on the backdrop closes a modal dialog; one that is not modal needs
  `closeOnOutsidePointer`.
- With `position="trigger"`, a dialog that fits on neither side of the trigger
  goes below or above it.

## Toast

`toast/`. Archive: `toast/`. API model:
`https://ui.shadcn.com/docs/components/base/toast.md` and
`https://base-ui.com/react/components/toast.md`.

```ts
const id = toast.add({ title: "Report copied", variant: "success" });
toast.update(id, { title: "Saved" });
toast.dismiss(id);
toast.promise(save(), { loading: "Saving", success: "Saved", error: "Not saved" });
```

| Part | Role and props |
|---|---|
| `createToastController()` | `toasts`, `add`, `update`, `dismiss`, `dismissAll`, `remove`, `promise` |
| `getToastController()` | the controller of the surrounding provider |
| `ToastProvider` | `controller`, `limit` (3), `defaultDuration` (5000), `pauseWhenPageHidden` (true), `label` |
| `ToastViewport` | `position="top-start"\|"top-end"\|"bottom-start"\|"bottom-end"`, `hotkey` (`"F6"`), `children: Snippet<[ToastRecord]>` |
| `ToastRoot` | `toast`, `swipeDirection`, one or several of `up`, `down`, `left`, `right`; without content the default toast |
| `ToastContent` | `icon` (true): the icon of the variant |
| `ToastTitle`, `ToastDescription` | without content the text of the toast |
| `ToastAction`, `ToastClose` | a `Button`; `ToastClose` without content is the cross |
| `ToastPositioner`, `ToastArrow` | toasts anchored to an element: `toast`, `anchor`, `side`, `align`, `sideOffset`, `collisionPadding`; `width`, `height` |

- Options: `id`, `title`, `description`, `variant`
  (`neutral`, `info`, `success`, `warning`, `error`, `loading`), `priority`
  (`normal`, `high`), `duration` (`null` stays; otherwise at least 5000 ms),
  `action: { label, onAction, dismissOnAction }`, `dismissible`, `data` (for
  custom rendering), `positioner` (anchored toast), `onClose`, `onRemove`.
- Adding an existing `id` updates that toast and starts its time anew.
- Without a `duration`, `error` and `loading` stay until dismissed.
- Stacked, expanding on hover and focus: `--toast-index`, `--toast-offset-y`,
  `--toast-height`, `--toast-frontmost-height`, `--toast-swipe-movement-x`,
  `--toast-swipe-movement-y`; `data-expanded`, `data-behind`, `data-limited`,
  `data-swiping`, `data-swipe-direction`.
- Swiping ignores controls and elements with `data-swipe-ignore`.
- Timers pause on hover, focus, a hidden page and while a modal dialog is open;
  a modal dialog makes everything outside it, toasts included, unusable.
- Announced through live regions (`high` priority is assertive). A toast never
  takes focus; the hotkey moves into the toasts and back, Escape dismisses the
  focused one.
- The controller is created in a component and handed down through context; no
  module-level singleton, because the server renders for several users.

## Pagination

`pagination/`. Archive: `pagination/`. Bits UI: `pagination`. Also used by
`DataTable`.

| Part | Props |
|---|---|
| `PaginationRoot` | `count` (items), `perPage` (1), `page` (1, bindable), `onPageChange`, `siblingCount` (1), `boundaryCount` (1), `loop`, `orientation`, `getHref` (renders links), `disabled`, `alwaysShow`, `label`, `children: Snippet<[{ pages, range, pageCount, currentPage }]>` |
| `PaginationList` | |
| `PaginationPrevious`, `PaginationNext` | `label: Snippet`, `aria-label` |
| `PaginationPage` | `page` (an item of `pages`), `aria-label` |
| `PaginationEllipsis` | `label` |
| `PaginationStatus` | `children: Snippet<[{ currentPage, pageCount }]>`; shown instead of the pages when they do not fit |
| `PaginationTrack` | `variant` (`"line"` or `"edge"`), `playhead` (on for `line`, off for `edge`), `label`, `getValueText` |

- `pages` holds `{ type: "page", value, key }` and `{ type: "ellipsis", key }`,
  always the same number of them, so that Next stays in place while paging.
- A `nav` with a name. Arrow keys move between the triggers along the
  orientation, Home and End jump; `loop` wraps around.
- The current page has `aria-current="page"` and `data-selected`;
  `data-state="current|available|disabled"`. Previous and Next at an end are
  only `aria-disabled`, so that they keep the focus.
- With `getHref` the address decides the page: the root does not set `page`.
- The track is optional. With `playhead` it is a slider; the page is taken over
  when the pointer or key is released. Without it, it is hidden from assistive
  technology.
- `edge` is the lower edge of a table and spans the width of the root.
- Page range, keys and track positions are pure helpers with `bun test` tests.

## Table

`table/`. Archive: `table/`.

| Part | Element | Props |
|---|---|---|
| `TableViewport` | `div role="region"`, focusable | `aria-label` or `aria-labelledby` (required) |
| `TableRoot`, `TableCaption`, `TableHeader`, `TableBody`, `TableFooter` | native | |
| `TableRow` | `tr` | `selected` |
| `TableHead` | `th` | `align="start"\|"end"` |
| `TableCell` | `td` | `align`, `valueKind="text"\|"record"` |
| `DataTable` | composes the parts | below |

`DataTable<T>`:

| Prop | Meaning |
|---|---|
| `data`, `columns`, `getRowId`, `label` | required; the table receives the whole collection |
| `state` (bindable), `onStateChange(state, reason)` | `sorting`, `query`, `columnFilters`, `page`, `pageSize`, `selectedIds`; created with `createDataTableState()` |
| `searchable` | a search field over searchable columns |
| `pageSizeOptions` | page size choice; pages use Pagination |
| `selection: { getLabel, canSelect? }` | row checkboxes with select-all, using Checkbox |
| `actions: Snippet<[{ state, selectedIds, selectedRows }]>` | toolbar actions |
| `loading`, `error` | Skeleton rows or an error message |
| `emptyContent`, `errorContent` | snippets; empty differs from no results |
| `playhead` | lets the edge under the rows be dragged through the pages |
| `tableAttributes` | native attributes of the `table` |

A column is `{ id, label, align?, valueKind?, cell?, getValue?, sort?,
searchable?, filter? }` with `sort: "text" | "number" | (left, right) => number`
and `filter: { type: "text" } | { type: "select", options }`. A column without
`getValue` only displays and needs `cell`.

Behaviour: a head cycles through ascending, descending and the order of the
data; rows without a value sort last in both directions. Search and filters go
back to the first page and clear the selection, so that no unseen row stays
selected. The footer is the Pagination with its table edge. `onStateChange` is
called once per change by the user, not while loading or after an error.

Sorting, search, filters, paging and selection are pure code in
`data-table-model.ts` with `bun test` tests. Inside the component the `state`
prop is renamed on destructuring (`state: tableState`) so that it does not
collide with the `$state` rune.

## VirtualList

`virtual-list/`. Model: TanStack Virtual (`https://tanstack.com/virtual/latest`),
which is only read for behavior and API, never imported. There is no archive
component.

| Part | Element | Props |
|---|---|---|
| `VirtualList` | `div`, focusable, with the `role` below | `label` (required), `count`, `estimateSize`, `item`, and the rest below |

| Prop | Meaning | Default |
|---|---|---|
| `count` | how many items there are, also those not rendered | required |
| `estimateSize` | pixels per item before it is measured; a number or `(index) => number` | required |
| `overscan` | items rendered beyond the visible part on each side | `4` |
| `gap`, `paddingStart`, `paddingEnd` | pixels between items and at both ends | `0` |
| `horizontal` | scrolls and places along the horizontal axis | `false` |
| `getItemKey` | a stable key, so that a measured size follows its item | the index |
| `measure` | measures rendered items, so that an item can be taller than estimated | `true` |
| `initialOffset` | the scroll position it starts at | `0` |
| `rangeExtractor` | `({ first, last, overscan, count }) => number[]`, the indexes to render | visible and overscan |
| `onChange` | called with `{ first, last, offset, viewport, scrolling, total }` | none |
| `onEndReached`, `endThreshold` | called once for each `count` when the last items come within `endThreshold` items of the visible part | `6` |
| `role`, `listRole`, `itemRole` | role of the scrolling element, of the element holding the items, and of each item; `itemRole="none"` leaves the item's role to what it renders | `region`, `list`, `listitem` |
| `item`, `header`, `footer` | snippets: `item` receives `{ index, key, start, size, end }`; `header` sticks to the start of the area; `footer` follows the last item | |

Methods on the instance (`bind:this`): `scrollToIndex(index, { align, behavior })`
with `align="start"|"center"|"end"|"auto"`, `scrollToOffset(offset, { behavior })`,
`measure()` (forgets the measured sizes) and `itemElement(index)`.

Not taken from the model: `lanes` (a masonry grid) and a virtualizer that
scrolls the window. Both are proposed before they are added.

- Only the items in view and the overscan are in the document, so `aria-setsize`
  and `aria-posinset` tell assistive technology how many there are and which one
  this is. `rowcount` and the like are the consumer's, through the native attributes.
- The scrolling element has a named region and is focusable, so that the arrow
  keys, `PageUp`, `PageDown`, `Home` and `End` scroll it. The component sets no
  height: the consumer gives the list a height or a `max-height`.
- Focus moves between items by the consumer: `scrollToIndex`, then
  `itemElement(index)`.
- A size is measured with a `ResizeObserver` for the key of the item; layout
  and the range are pure code in `helpers.ts` with `bun test` tests.

## Floating content

Select, Combobox, Tooltip, anchored Toast and Dialog at its trigger place content next to
an element. Each component has its own positioning code in its own folder; they
are different kinds of component and do not share it.

| Prop | Meaning | Default |
|---|---|---|
| `side`, `sideOffset` | `top`, `right`, `bottom`, `left` and the distance | per component, `0` |
| `align`, `alignOffset` | `start`, `center`, `end` and the shift | `center`, `0` |
| `avoidCollisions` | flip and shift to stay visible | `true` |
| `collisionBoundary`, `collisionPadding` | what to stay inside and how far from it | viewport, `0` |
| `arrowPadding` | distance of the arrow from the corners | `0` |
| `sticky` | `partial` or `always` along the alignment axis | `partial` |
| `hideWhenDetached` | hide when the anchor is scrolled out of view | `false` |
| `updatePositionStrategy` | `optimized` or `always` (every frame) | `optimized` |
| `strategy` | `fixed` or `absolute` | `fixed` |
| `customAnchor` | element, selector or measurable to anchor to | the trigger |

The content exposes `data-side`, `data-align`, `data-starting-style`,
`data-ending-style` and `--<name>-content-transform-origin`,
`--<name>-content-available-width`, `--<name>-content-available-height`,
`--<name>-anchor-width`, `--<name>-anchor-height`.

`escapeKeydownBehavior` and `interactOutsideBehavior` take `close`, `ignore`,
`defer-otherwise-close` or `defer-otherwise-ignore`; the `defer` values hand the
event to the layer around this one.

## Replaced by the platform

| In the model | Here |
|---|---|
| `Portal` parts | native top layer (`popover`, `showModal()`), nothing is moved in the DOM |
| `Dialog.Overlay` | `::backdrop`, styled by `DialogContent` |
| `trapFocus`, `preventBodyPointerEvents` of a modal dialog | `showModal()` does both; `modal={false}` turns both off |
| Bits UI "Agent Support" attributes | not part of the control; Bits UI specific tooling |

A new entry in this table is proposed before it is added.
