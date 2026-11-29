# Diagnostics

> **Status: in progress.** Specification for #17, implemented phase by
> phase (see [Order](#order)); sections that are implemented say so. It is
> shaped by the playback stall of #16, whose analysis needed hand-written
> tools, and it depends on the [format versioning](format-versioning.md)
> rules introduced together with it.

Diagnostics help developers understand a replay: how it was recorded, what
it contains and how its playback behaves. Everything is derived from data
the framework already has: packets, segments and counters. Nothing is
reconstructed from Bukkit events.

| Piece | What | Where |
|---|---|---|
| [Recording diagnostics](#recording-diagnostics) | `diagnostics.json` written with every replay | `replay-core`, `replay-format` |
| [Playback diagnostics](#playback-diagnostics) | counters, rolling windows, stall monitor, JFR events per session | `replay-api`, `replay-core` |
| [Offline tool](#offline-tool) | `replay-diagnostics` command line: inspect, verify, analyse, report | new module `replay-diagnostics` |
| [Bundles](#bundles) | export and import of a replay with its catalog entry | `replay-core`, example plugin |
| [Viewer](#viewer) | web page that shows reports as charts and tables; opened from a link in chat, from a file or from the offline tool | new module `replay-viewer` |
| [Styleguide](#styleguide) | design tokens, logo, chart palette shared by every surface | new module `replay-design` |

## Lessons from spark

[spark](https://spark.lucko.me/) is the profiler Paper bundles. It was run
on a Paper 26.3 test server with a 32,000-block TNT chain to see what it
reports and how.

| spark | Taken over |
|---|---|
| TPS over 5 s, 10 s, 1 min, 5 min, 15 min; tick duration as min / median / 95th percentile / max over 10 s and 1 min | playback counters as rolling windows with the same statistics, not only totals |
| `WindowStatistics` per time window in a profile: ticks, CPU, TPS, MSPT median and max, players, entities, chunks | the `timeline` of `diagnostics.json` |
| `tickmonitor` and `gcmonitor` report single outliers above a threshold instead of logging continuously | the playback [stall monitor](#stall-monitor) |
| a profile file carries its context: platform, system, JVM arguments, entity counts per world, game rules, server configs with secrets removed | `diagnostics.json` carries environment and limits, documented field by field, with no player data |
| a command uploads the data to bytebin and answers with a link in chat; one click opens the viewer in the browser of the player's PC | the same flow through a configurable [report publisher](#report-links); the report is encrypted and the key travels only in the link, so the store never sees plaintext |
| upload failure falls back to a local file that the viewer opens by drag and drop | the same fallback, and `file` is the default publisher |
| `activity.json` logs who ran what | export and import are logged in an audit log |
| permission per subcommand (`spark.<command>`) | permission per command |
| protobuf with fixed field numbers, removed fields reserved, a data version field | the feature rules of [format versioning](format-versioning.md) |

## Recording diagnostics

> Implemented in phase 1.

The writer collects counters while it writes the segments and stores them as
`diagnostics.json` at the root of the replay. The file belongs to the
optional feature `diagnostics`: it is listed in the manifest as a `FEATURE`
file with its digest, playback never fetches it, and a reader that does not
know the feature ignores it. `RecordingDiagnostics` and
`RecordingDiagnosticsCodec` in `replay-format` define and read the file, so
the offline tool needs nothing else.

### Content

```json
{
  "schema": 1,
  "environment": {
    "framework": "0.2.0", "adapterId": "paper-26.3", "protocolVersion": 776,
    "registryFingerprint": "…", "payloadVersion": 1, "minecraftVersion": "26.3",
    "server": "Paper 26.3-263-894b2e1 (MC: 26.3)",
    "java": "Eclipse Adoptium 26.0.2", "os": "Linux amd64"
  },
  "limits": {
    "maxSegmentBytes": 16777216, "maxSegmentDurationNanos": 30000000000,
    "maxQueueBytes": 67108864, "checkpointIntervalNanos": 10000000000
  },
  "packets": [ { "id": 99, "name": "set_entity_motion", "disposition": "STATEFUL" } ],
  "tracks": [
    {
      "id": 1, "kind": "WORLD", "label": "minecraft:overworld",
      "frames": 0, "payloadBytes": 0, "peakFramesPerTick": 0, "checkpoints": 0,
      "segments": [
        { "ordinal": 0, "startNanos": 0, "endNanos": 0, "frames": 0,
          "payloadBytes": 0, "storedBytes": 0, "ticks": 0, "peakFramesPerTick": 0 }
      ],
      "topPackets": [ { "packetId": 99, "frames": 0, "payloadBytes": 0 } ]
    }
  ],
  "health": {
    "queuePeakBytes": 0, "queueLimitBytes": 67108864,
    "outOfScope": 0, "recipientCopiesMerged": 0
  },
  "timeline": [
    { "startNanos": 0, "endNanos": 10000000000, "frames": 0, "payloadBytes": 0,
      "ticks": 200, "msptMin": 0.4, "msptMedian": 1.2, "msptP95": 3.0, "msptMax": 12.7,
      "entities": 0, "chunks": 0, "players": 0 }
  ]
}
```

- **Absent values.** A limit that was not set, or a value that was not
  measured, is left out of the file and reads as `null`.
- **`packets`** is the complete clientbound play table of the adapter's
  registry. It is small and makes the offline tool independent of adapter
  JARs.
- **`tracks`**: frames, payload bytes and the peak frames per server tick per
  track and per segment, the stored size of every segment file, the number
  of checkpoints, and the ten packet types with the most frames.
- **`timeline`** uses fixed windows of 10 seconds of recording time instead
  of segments, because each track rotates its segments independently. The
  last window ends with the last frame.
- **MSPT, entities, chunks and players** come from the port `ServerProbe`,
  which the runtime implements as `PaperServerProbe`: tick durations from
  `ServerTickEndEvent` for the last two minutes, entity, chunk and player
  counts of the whole server sampled once per second. The core knows no
  Paper; without a probe the load fields are absent.
- **`health`** shows how close the capture queue came to its limit and what
  the recording left out: packets outside its scope, and copies of one
  packet sent to several players that were merged into one frame. Packets
  the capture policy filters out are dropped by the adapter before any
  recording sees them and are not counted.
- A queue overflow ends the recording with `QUEUE_OVERFLOW`, and a failed
  recording publishes no artifacts, so it has no `diagnostics.json`.
- **Best effort.** If the file cannot be written, the recording is published
  without it and a warning is logged.
- **Privacy:** no player names, UUIDs, chat, IP addresses or server
  configuration values. The schema above is the complete list.

### Cost

Per frame: a few increments, two of them in arrays indexed by packet ID, and
a comparison of the server tick. Per segment and per window: one small
object. No allocation per frame.

## Playback diagnostics

*Implemented in phase 4.* `PlaybackMetricsRecorder` in
`core.playback.metrics` measures one session. The playback path reports to
it through `PlaybackObserver` (segment loads and evictions from
`PlaybackBuffer`, frame queries and emission from `PacketScheduler`, status
changes from the timeline); code without a session uses
`PlaybackObserver.NONE`.

### Metrics

`PlaybackSession.metrics()` returns a read-only `PlaybackMetrics` record,
like `RecordingSession.metrics()` does for recordings. Counters run since
the session opened; values marked *window* are also given over the last 10
seconds and the last minute with count, min, median, 95th percentile and
max.

| Group | Values | #16 |
|---|---|---|
| Buffering | episodes, **stalls** (episodes that interrupted playing, as opposed to seeks), total time, longest episode, the running episode | the acceptance criterion |
| Segments | loads, of them fetched from storage, evictions, **reloads after eviction**; load, decode and insert time *window* | cause 2: the prefetch evicts the segment being played |
| Buffer | resident segments, resident frames, accounted bytes and budget, over every buffer of the session | cause 3: accounting below real cost |
| Scheduler | frames sent, frames per second over 10 s, **query time of the frames due** *window*, lag of the last frame sent behind the position | cause 1: linear scans under the lock |
| Outbound | queue depth and peak, from `ViewerStream.outboundQueueDepth()` (default `0`; the Paper bridge reports its `ViewerOutboundQueue`) | point 5: outbound throughput |
| GC | collections and collection time of the server while the session was open | heap growth during the burst |

Timing is measured per segment and per query, never per frame. A window
keeps the samples of the last minute in a ring of 65,536; a distribution is
computed only when `metrics()` is called.

### Stall monitor

Like spark's `tickmonitor`, the stall monitor reports single events above a
threshold, once per event, as a warning in the log and as the framework
event `PlaybackDiagnostic` (`STALL`, `SLOW_SEGMENT_LOAD`,
`RELOAD_AFTER_EVICTION`):

- a stall longer than `stallThreshold` (default 1 s), with the buffer
  state: resident segments and frames, bytes, loads and evictions so far;
- a segment load slower than `slowLoadThreshold` (default 250 ms), with
  frames, bytes, and the time to find or fetch, decode and insert it;
- a reload of a segment evicted less than `reloadWindow` (default 5 s)
  earlier.

The thresholds are set in `config.json` under `playback.diagnostics`
(see [configuration](configuration.md#playback-resources)).

### Flight recorder events

Every load, eviction and buffering episode is also a JDK Flight Recorder
event in the category *Replay Framework*: `dev.voldechse.replay.SegmentLoad`
(with cache, decode and insert time), `…Buffering`, `…Eviction`, and
`…FrameQuery` for queries of 5 ms or more. They cost nothing while no
recording runs and can be inspected next to GC and thread data in JDK
Mission Control.

### Access

- `/replay debug` in the example plugin shows the metrics of the viewer's
  own session; `/replay debug dump` writes them with the snapshot to
  `plugins/ReplayExample/diagnostics/<session>.json` (permission
  `replay.command.debug`).
- On session close, a one-line summary is logged when
  `playback.diagnostics.logOnClose` is enabled.

### What the code already shows for #16

Reading the playback path for the measurements made three costs visible
that the metrics now put numbers on:

- `MemoryPacketBuffer.framesBetween` walks every resident frame under the
  buffer's lock instead of the requested range, and the scheduler asks
  again after every 1,024 frames it sends. With 960,000 frames in memory the
  cost grows with the square of the burst (query time).
- A disk-cache hit verifies the SHA-256 of the whole segment file before
  every load (load time minus decode and insert).
- The Paper bridge sends at most 128 operations per event-loop turn with a
  pause of 1 ms between turns, about 128,000 packets per second; the burst
  of the test recording peaks at 8,117 frames per tick, about 162,000 per
  second (outbound depth).

## Offline tool

`replay-diagnostics` is a command line program. It depends on
`replay-format` and nothing that needs a server. It ships as one executable
JAR: `java -jar replay-diagnostics.jar <command>`.

**Input** is a replay directory in the layout of local storage
(`manifest.json`, `tracks/…`), a [bundle](#bundles), or a
`diagnostics.json` alone.

| Command | Output |
|---|---|
| `inspect <replay>` | manifest, compatibility result and required adapter, tracks (kind, world or subject, segments, checkpoints, frames, stored and raw bytes), recording diagnostics |
| `segments <replay> [--track N]` | per segment: time range, frames, payload, stored size, ticks, peak frames per tick, measured decode time |
| `histogram <replay> [--track N] [--segment K] [--top N]` | packet types by frames and bytes |
| `density <replay> [--track N] [--bucket 1s]` | frames per time bucket, to find bursts |
| `verify <replay>` | digests and sizes, every segment decoded, index monotonic, seek points inside their segments, checkpoint ordinals consistent across tracks; exit code `0` or `1` |
| `report <replay> [-o report.html] [--json]` | everything above as `report.json`, or embedded in the [viewer](#viewer) as one HTML file |
| `compare <report> <report>` | two reports side by side, for before and after a fix |
| `open <replay or file>` | builds the report, serves the [viewer](#viewer) on `localhost` and opens the browser |

Every command prints tables and accepts `--json`. Packet names come from
`diagnostics.json`; for a replay without it, `--packets <packets.json>`
reads the vanilla data generator report, otherwise numeric IDs are shown.

**Command line parsing** uses Clikt, the Kotlin counterpart of picocli:
usage help, typo suggestions, `--version`, consistent exit codes and shell
completion, contained in the tool's JAR and never loaded by a server. A
hand-written parser would cost about a day for the same commands and keep
help texts in sync by hand. The module is written in Kotlin (see
[Language](#language)).

## Bundles

A bundle moves one replay with its catalog entry to another server or a
development setup.

```
<replayId>.replay.zip
├── bundle.json                  version, features, provenance, SHA-256 of catalog.json and replay/manifest.json
├── catalog.json                 catalog entry and the current metadata
├── metadata-revisions.ndjson    optional: the metadata history, one revision per line
└── replay/
    ├── manifest.json            pins every artifact by its digest
    ├── diagnostics.json
    └── tracks/…
```

- The archive stores entries uncompressed; segments are compressed already.
- `bundle.json` follows the feature rules of
  [format versioning](format-versioning.md): `bundleVersion`,
  `requiredFeatures`, `optionalFeatures`.
- **Metadata history** is not exported by default, like Grafana and GitLab
  export the current state. `--with-history` adds
  `metadata-revisions.ndjson`, which an importer may skip.
- **Provenance:** export time, framework version, source adapter and the
  original replay ID.

### Export

Only replays with status `AVAILABLE`. Artifacts are fetched through
`ReplayArtifactReader.fetchVerified`, so every digest is checked while the
bundle is written. Bundles are written to `plugins/ReplayExample/bundles/`
only, never to a path from the command.

### Import

1. Unpack into a temporary directory with protection against path traversal,
   symbolic links and oversized entries.
2. Verify `bundle.json`, the digests of `catalog.json` and `manifest.json`
   and every artifact against the manifest.
3. **Replay ID:** if it exists in the catalog, the import is rejected. With
   `--new-id` a new ID is assigned: only `manifest.json` is rewritten, the
   original ID is kept in the provenance.
4. Stage, put and publish the artifacts in storage.
5. Create the catalog entry directly as `AVAILABLE` through a new
   repository operation `ReplayRepository.importAvailable`. The existing
   transitions start at `INITIALIZING` and are not replayed. `createdAt` is
   kept; the import time and provenance are written as the first metadata
   revision.

A replay whose adapter is missing is imported anyway; the compatibility
check reports `ADAPTER_MISSING` until the adapter is present.

### Commands and audit

`ReplayService.exportReplay(id, options)` and
`ReplayService.importReplay(file, options)` carry the logic. The example
plugin offers `/replay export <id> [--with-history]` and
`/replay import <file> [--new-id]` with the permissions
`replay.admin.export` and `replay.admin.import`. Every export and import is
appended to `plugins/ReplayExample/bundles/audit.log`: who, when, which
replay, which file.

### Privacy

A replay holds raw packets: player names, UUIDs, skins, chat, inventories. A
bundle is as sensitive as the replay. The export command says so, and the
documentation states it. An anonymizing export would rewrite packets per
adapter and is out of scope.

## Viewer

A web page in the spirit of the spark viewer: it shows reports as charts and
tables and runs entirely in the browser. It is opened from a link in chat,
from a file, or by the offline tool.

### How spark does it

1. `/spark profiler stop` serializes the profile as protobuf, gzips it and
   `POST`s it to bytebin (`/post`, `Content-Type: application/x-spark-sampler`,
   `Content-Encoding: gzip`). bytebin answers with a random key in the
   `Location` header.
2. The command answers with the URL `https://spark.lucko.me/<key>` as a chat
   component with a `ClickEvent.openUrl`. The Minecraft client asks for
   confirmation and opens it in the browser of the player's PC.
3. The viewer (Next.js, React) fetches `/<key>` from bytebin, which allows
   cross-origin reads, decodes the protobuf and renders it.
4. If the upload fails, spark writes a `.sparkprofile` file and points to
   the viewer, which opens such files by drag and drop.
5. Live mode (`/spark profiler open`, `/spark health`) embeds a channel ID
   and the server's public key in the upload. The server pushes signed but
   unencrypted updates through a bytesocks relay; a viewer must be trusted
   with `/spark profiler trust-viewer`.

The key is a capability: anyone with the link reads the data, and the
public instance keeps uploads for 90 days. bytebin and bytesocks can be
self-hosted (`ghcr.io/lucko/bytebin`).

### Report links

The same flow, with three differences: the store is configurable, the store
never sees plaintext, and nothing leaves the server unless the operator
configured it.

```
/replay debug report            (or: /replay report <replayId>)
  └─ build report ──► gzip JSON ──► encrypt (AES-256-GCM, random key)
                                      └─ ReportPublisher.publish(bytes) ──► location
chat:     [Open diagnostics report]  https://<viewer>/#/r/<location>?k=<key>
browser:  the viewer reads the fragment, fetches <location>, decrypts, renders
```

- **Encryption.** The key exists only in the URL fragment (`#…`), which
  browsers never send to a server. The store holds ciphertext; whoever has
  the link reads the report, whoever has only the store does not. The viewer
  decrypts with the browser's Web Crypto API.
- **`ReportPublisher`** is a port with three implementations:

  | Publisher | Location | Use |
  |---|---|---|
  | `file` (default) | `plugins/ReplayExample/diagnostics/<id>.replayreport` | no network; the chat shows the path and a link to the viewer, which opens the file by drag and drop |
  | `bytebin` | a bytebin-compatible store the operator runs | the spark experience: one click in chat |
  | `storage` | the configured artifact storage, through a pre-signed URL with an expiry (S3) | no extra service where S3 is already used |

  The public spark instance is not used: it belongs to spark.
- **Chat message.** Only the sender receives the link, with a hover text
  that states what the report contains and when the link expires. A failed
  upload falls back to `file`, like spark.
- **Audit.** Every published report is logged with sender, time, replay and
  location, like spark's activity log.
- **Permission.** `replay.diagnostics.report`.
- **File format.** `.replayreport` is the encrypted, gzipped JSON behind a
  small header (`RFR1`, version, nonce). The key of a file report is shown
  in chat once and is entered in the viewer when the file is opened.

A live view like spark's `health` is not part of the first version. With a
bytesocks-compatible relay it could follow the same pattern, with encrypted
rather than only signed updates.

### Report content

| Report | Built by | Content |
|---|---|---|
| Replay report | `/replay report <id>`, `replay-diagnostics report` | `diagnostics.json`, segment table, histograms, density (downsampled), compatibility |
| Session report | `/replay debug report` | the playback metrics of the sender's session with the window history, stall events, buffer residency over time |
| Comparison | the viewer | two reports of either kind side by side |

Every input has a JSON schema in
`replay-diagnostics/src/main/resources/schema/`, versioned with the feature
rules of [format versioning](format-versioning.md); the viewer's TypeScript
types are generated from it. Reports contain no player names, UUIDs, chat
or server configuration values. A session report names the replay ID.

### Views

- **Overview:** environment, limits, compatibility, tracks.
- **Timeline:** frames, bytes and MSPT over recording time, per track,
  with the bursts marked; zoom from the whole replay to single ticks.
- **Segments:** sortable table with frames, sizes, peak frames per tick and
  decode time; outliers highlighted.
- **Packets:** histogram per track and per segment.
- **Playback session:** buffering episodes on the timeline, segment
  residency over time (loads, evictions, reloads), windowed metrics.
- **Compare:** two reports side by side, for before and after a fix.

### Technology

- Svelte 5 with TypeScript, built with Vite.
- Charts with [LayerChart](https://layerchart.com) 2, which is built on
  Svelte 5 and draws SVG, Canvas or HTML layers. Dense series (millions of
  frames) are downsampled when the report is built, one min/max pair per
  pixel bucket, and drawn on a Canvas layer.
- The viewer is self-hosted; there is no public instance of the project.
  The build is a static site, shipped as a container image that serves it
  and as a plain directory for any web server. A `docker-compose.yml` in
  `replay-viewer/` runs it together with a bytebin store, so one deployment
  gives the full one-click flow. The runtime learns the address from the
  setting `diagnostics.viewer-url`; without it, chat messages show the file
  path only.
- The same build is also produced as one HTML file through
  `vite-plugin-singlefile`, which `replay-diagnostics report -o report.html`
  embeds with the data, for use without any hosted viewer.
- Module `replay-viewer/` with its own `package.json`. Gradle runs the Node
  build through the node-gradle plugin. The CI needs Node; local Java builds
  without the viewer remain possible.

## Styleguide

The viewer, the desktop program and the in-game messages share one visual
identity, defined once.

- **Logo.** The draft is a hand-drawn "R" that contains a rewind mark: a
  vertical bar with a chevron, the "skip back" symbol of media players. It
  is redrawn as an SVG with a constant stroke width, as a full mark, a
  monochrome mark and a small mark for favicons and the chat prefix.
- **Design tokens** in one source file (`replay-design/tokens.json`):
  colors, typography, spacing, radii, elevation and motion, each in a light
  and a dark theme. A build step generates CSS custom properties for the
  viewer and a Kotlin theme for the desktop program, so the values cannot
  drift apart.
- **Data colors.** A categorical palette for the track kinds (`GLOBAL`,
  `WORLD`, `STATE`, `BLOCK_STATE`), a sequential palette for density and
  heat maps, and status colors (healthy, warning, stall, failure), checked
  for contrast and color vision deficiency in both themes.
- **Components.** Stat tile, card, data table, timeline, legend, empty and
  error states, with usage rules and examples on a styleguide page that the
  viewer build publishes next to the viewer.
- **Chat.** The prefix, colors and hover texts of the in-game messages use
  the same status colors, mapped to the nearest text colors Minecraft can
  show.

## Desktop program

An offline program opens `.replayreport` files, bundles and replay
directories without a browser and without a network, also for replays far
too large for a browser to decode.

| | Kotlin, Compose Multiplatform | Rust, GPUI |
|---|---|---|
| Maturity | desktop declared stable by JetBrains | pre-1.0, breaking changes between versions, tied to Zed |
| Format reader | uses `replay-format` directly on the JVM | must be rewritten in Rust and kept in sync |
| Charts and tables | KoalaPlot (0.x) and own components | gpui-kit components with charts and virtual tables (third party) |
| Distribution | installer with a bundled runtime (larger) | one native binary (small) |
| Styleguide | Kotlin theme generated from the tokens | tokens would need a third generator |

**Recommendation: Kotlin with Compose Multiplatform**, because it reads the
format with the code that writes it. A Rust program would carry a second
implementation of every format version, against the rule that readers stay
correct forever.

The web viewer comes first. The desktop program follows it as phase 8 and
reuses what the viewer establishes: the report schemas, the views and the
styleguide tokens. Until then, `replay-diagnostics open <file>` decodes on
the JVM, serves the viewer on `localhost` and opens the browser, which
covers offline use without a second user interface.

## Language

New modules are written in Kotlin. Existing modules stay in Java, and so
does code that the server loads or that consumers of the API use:

| Module | Language | Reason |
|---|---|---|
| `replay-diagnostics` (offline tool) | Kotlin | new, runs on its own; Clikt for the command line |
| desktop program | Kotlin | new, Compose Multiplatform |
| counters, `ServerLoadProbe`, `ReportPublisher`, bundles in `replay-core`, `replay-api` | Java | existing modules, loaded by the server; consumers of the API write Java; a second runtime library could clash with other plugins |
| `replay-viewer` | TypeScript | runs in the browser |
| `replay-design` | JSON tokens and generators | shared by viewer and desktop program |

Kotlin 2.4 supports Java 26, the project's toolchain.

## Order

The project starts over: existing replays and the catalog are discarded, so
the format changes come first and the reference recording of #16 is
recorded again in the new format, with `diagnostics.json`.

| Phase | Content | Branch | Based on |
|---|---|---|---|
| 0 | This specification | `docs/17-diagnostics-spec` | epic |
| 1 | [Format versioning](format-versioning.md) and recording diagnostics; reset of catalog and storage | `feat/17-format-versioning` | phase 0 |
| 2 | Offline tool: `inspect`, `segments`, `histogram`, `density`, `verify`, `report --json` | `feat/17-diagnostics-cli` | phase 1 |
| 3 | Bundles; the new reference recording of #16 is published as a bundle | `feat/17-replay-bundles` | phase 1 |
| 4 | Playback metrics, stall monitor, flight recorder events | `feat/17-playback-metrics` | phase 1 |
| 5 | Fixes of #16, measured with phases 2 and 4 | `fix/16-dense-playback` | phases 2 and 4 |
| 6 | Styleguide: logo, tokens, palettes, styleguide page | `feat/17-design-system` | epic |
| 7 | Viewer, report links (`file`, `bytebin`, `storage`), `report.html`, `compare`, `open` | `feat/17-diagnostics-viewer` | phases 2, 4 and 6 |
| 8 | Desktop program (Kotlin, Compose Multiplatform); optional | `feat/17-desktop-viewer` | phase 7 |

The diagnostics module is one [epic](../CONTRIBUTING.md#epics): every
phase is its own branch and pull request into `epic/17-diagnostics`, and
`master` receives the epic as a whole once every phase is merged and the
acceptance criteria below hold. A phase whose base is merged starts from
the epic branch; a phase whose base is still open is stacked on it.

## Acceptance

The reference recording of #16 (about 18,000 TNT ignitions from minute 16):

- `density` shows the burst; `segments` reproduces the table of #16.
- The playback metrics show the stall in numbers: buffering episodes and
  their length, reloads after eviction, query time of `framesBetween`.
- After the fixes of #16, `compare` and the metrics show the improvement on
  the same recording.
- `/replay debug report` during the burst produces a link that opens the
  session report on another PC.
