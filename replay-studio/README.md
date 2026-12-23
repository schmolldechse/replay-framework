# Replay Studio

Replay Studio is the plugin a server installs to record, browse and watch
replays. It is built on the public API of the Replay Framework and shows how
an integration uses it: commands, dialogs, a playback overlay, control items
and a viewer environment. The framework itself ships no user interface.

| | Replay Framework | Replay Studio |
|---|---|---|
| Plugin | `ReplayFramework` (`replay-runtime-paper`) | `ReplayStudio` |
| Package | `dev.voldechse.replayframework.*` | `dev.voldechse.replayframework.studio.*` |
| Depends on | Paper | Paper and the framework API |
| Resource pack | none | required to watch a replay |

## Packages

| Package | Content |
|---|---|
| `command` | the `/replay` command tree, built on Brigadier, with one argument type for replay IDs, recording sessions, times, speeds and metadata keys |
| `gui` | the kit for dialogs drawn with the resource pack; see [GUI.md](GUI.md) |
| `menu` | the replay dialogs: list, search, details, delete |
| `ui` | playback overlay, hotbar, control items, the menu of recorded players |
| `viewer` | viewer worlds, the saved state of a viewer and its recovery |
| `framework` | notices when the framework is ready and when it goes |
| `resourcepack` | delivery of the resource pack |
| `message`, `i18n` | colors and styles of messages, translations |
| `diagnostics` | audit log of reports, inspections and edits |

The resource pack is built by `replay-studio-resource-pack`; see its
[README](../replay-studio-resource-pack/README.md).

## When the framework does not run

Replay Studio starts when the framework publishes its service. If the framework
disables itself, because it does not fit the server or cannot reach its
database, Replay Studio says so once and is disabled with it; the reason is in
the framework's own message. `/replay` is then unknown.

A viewer whose playback a crash ended is restored the next time they join a
server on which both plugins run. Until then their saved state stays in
`plugins/ReplayStudio/viewer-snapshots`.

## Commands

| Command | Permission |
|---|---|
| `/replay list`, `info` | `replay.list` |
| `/replay play`, `pause`, `resume`, `restart`, `seek`, `marker`, `forward`, `rewind`, `speed`, `leave` | `replay.play` |
| `/replay record start`, `stop` | `replay.record.start`, `replay.record.stop` |
| `/replay delete` | `replay.delete` |
| `/replay metadata get`, `history` | `replay.metadata.read` |
| `/replay metadata set`, `remove` | `replay.metadata.write` |
| `/replay edit` | `replay.metadata.read` and `replay.metadata.write` |
| `/replay report` | `replay.report` |
| `/replay inspect` | `replay.inspect` |
| `/replay debug` | `replay.debug` |

A permission names what somebody can do or see, not a command, and every way
to it asks for the same one: `replay.play` includes the control items in the
hotbar, and `/replay info` shows the metadata values only with
`replay.metadata.read`. `replay.list.unavailable` adds the failed and unfinished
replays to the list. The server knows all of them (`StudioPermission`), so
permission plugins offer them; operators have them by default, and nobody else.

A player without the permission of a command is
shown Minecraft's own unknown command message. The replay list, the search and
the details of a replay are dialogs. [Diagnostics](../docs/diagnostics.md)
describes reports, inspections and edits.

## Viewer environment

A viewer watches a replay in a viewer world, one per dimension, and keeps
flying freely in adventure mode. The control items need the hotbar, so
spectator mode is not used. The HUD shows full health, full food and no
experience, so no real values are visible.

Before a playback starts, the state of the player is written to
`plugins/ReplayStudio/viewer-snapshots/<uuid>.json`. The file is the source
of truth: it is written before the player is changed and deleted only after a
successful restore.

| State | Captured |
|---|---|
| location | world, position, rotation |
| game mode | yes |
| inventory | contents, armor, off hand, cursor |
| vitals | health, food, saturation, exhaustion |
| experience | level, progress, total |
| movement | allow flight, flying, gravity, fall distance |
| flags | invulnerable, invisible, glowing, collidable, fire and freeze ticks |
| effects | potion effects |
| scoreboard | kept in memory only; after a crash the player gets the main scoreboard |

Items are stored with Paper's `ItemStack.serializeAsBytes`, which carries the
data version. The file is versioned JSON, written through the
[document kit](../replay-document/README.md). Vehicles and passengers are not
restored: the viewer leaves the vehicle when entering and when restored.

| Case | Flow |
|---|---|
| leave the playback | restore from the snapshot, then delete the file |
| the viewer quits | restore in the same tick, before Paper saves the player; the viewer rejoins normally |
| server stop or plugin disable | restore every viewer synchronously in `onDisable` and unload the viewer worlds |
| crash | restore on the next join; viewer worlds are deleted on start |
| original world missing | spawn of the main world |
| restore partly fails | the file stays, the restore is retried on the next join and a warning is logged |

Every facet is restored even when another one fails. A restore teleports
synchronously. How an integration reacts to the end of a playback is described
in [prepare the viewer](../docs/playback.md#prepare-the-viewer).

## Playback overlay and control items

The overlay is one line in the action bar: the state icon, `position /
duration`, the speed (or what is the matter: paused, buffering, ended, failed)
and a thin track below. A band of 62 % black lies behind it, which keeps the
white text above a contrast of 4.5 : 1 on snow, the brightest ground. While a
replay prepares or buffers, a spinner is shown in the middle of the screen. The
pieces are images of the resource pack, put together by `PlaybackStatusLayout`
with `gui.layout.Strip`.

The hotbar holds play and pause, rewind, forward, speed, restart, the
recorded players and leave. The slots, items, models and the seek distance
(10 seconds) are fixed in `StudioItemModels`; they cannot be configured. The
textures are drawn at 128 by 128 pixels from the icon files of the resource
pack and can be replaced by PNG files.

## Markers

The markers of a replay ([Mark points in time](../docs/recording.md#mark-points-in-time))
show as ticks on the track of the playback overlay, in the colour of their
style or white. Two markers on the same column draw one tick.

- `playback.markers-in-overlay` in `config.yml` turns all ticks on (default)
  or off.
- `/replay marker <number>` seeks to a marker. Numbers follow the
  order of time; the suggestions show the time and kind of each. It needs the
  `replay.play` permission, like the other playback commands.

## Resource pack

Each release carries `replay-studio-resource-pack-<version>.zip`, built
together with the plugin. The plugin knows its address and its SHA-1, so
nothing needs to be configured.

- `resource-pack.url` in `config.yml` names another address, for own hosting and
  for builds that are not a release. It has to serve the same ZIP: the plugin
  draws with the glyph numbers of its own pack, and a client refuses any other.
  The URL is HTTPS; plain HTTP is accepted for `localhost` and `127.0.0.1`.
- The pack is sent when a player first opens a replay. It is not forced: a
  player who declines is told so and the replay does not open.
- A client has 15 seconds to load it. This and the translated prompt are not
  configurable.
- Assets are in the namespace `replay_studio`. Vanilla textures are not
  overridden.

## Messages and translations

German and English are provided; English is the default and the client's
locale picks the language. The bundles are `lang/en.properties` and
`lang/de.properties`, loaded into a `MiniMessageTranslationStore` that is
registered in the `GlobalTranslator`. They cannot be overridden.

- Code sends `Component.translatable` with named arguments. Arguments are
  never parsed as MiniMessage.
- Keys are `replay-studio.<area>.<subject>.<role>`, words joined by hyphens.
  Roles are `message`, `warning`, `error`, `button`, `hover`, `title`,
  `subtitle`, `item` and `console`. What several areas use is under `common`.
  The keys of the dialogs are under `replay-studio.gui`.
- `message.StudioStyle` defines every color as a tag named after its meaning
  (`<prefix>`, `<highlight>`, `<muted>`, `<success>`, `<warning>`, `<error>`,
  `<button>`). The bundles use no colors of their own.
- Items, lore and dialogs are not translated by the `GlobalTranslator`; they
  are rendered per player with `GlobalTranslator.render(component, locale)`
  before they are sent.
- IDs are shortened, with the full ID on hover and copy on click.
- The console and the server log are English. Unexpected failures are logged
  as errors, failed viewer actions as warnings.

## Colors

The palette follows the [viewer](../replay-viewer/docs/styleguide.md), with
the purple of the logo as the lead color:

| Token | Value | Use in game |
|---|---|---|
| `accent` | `#a5a0f5` | frames, hover, selection, the prefix |
| `accent-hover` | `#bcb8f8` | highlighted text |
| `accent-subtle` | `#26244a` | panel header |
| `surface-raised` | `#18181b` | panel |
| `surface-page` | `#0e0e10` | panel background |
| `ink` / `ink-muted` | `#f0efec` / `#98968f` | text / dimmed entries |
