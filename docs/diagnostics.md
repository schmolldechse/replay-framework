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
| [Replay analysis](#replay-analysis) | report of a stored replay: contents, density, integrity | new module `replay-analysis` |
| [Viewer](#viewer) | web page that shows reports as charts and tables; opened from a link in chat or from a file | new module `replay-viewer` |
| [Packet inspector](#packet-inspector) | single packets of a stored replay: metadata and decoded fields | `replay-api`, `replay-core`, adapters |
| [Styleguide](#styleguide) | logo, theme and data colors | `replay-viewer` |

## Lessons from spark

[spark](https://spark.lucko.me/) is the profiler Paper bundles. It was run
on a Paper 26.3 test server with a 32,000-block TNT chain to see what it
reports and how.

| spark | Taken over |
|---|---|
| TPS over 5 s, 10 s, 1 min, 5 min, 15 min; tick duration as min / median / 95th percentile / max over 10 s and 1 min | playback counters as rolling windows with the same statistics, not only totals |
| `WindowStatistics` per time window in a profile: ticks, CPU, TPS, MSPT median and max, players, entities, chunks | the `timeline` of `diagnostics.json` |
| `tickmonitor` and `gcmonitor` report single outliers above a threshold instead of logging continuously | the playback [stall monitor](#stall-monitor) |
| a profile file carries its context: platform, system, JVM arguments, entity counts per world, game rules, server configs with secrets removed | `diagnostics.json` carries environment and limits, documented field by field, with player and world names as the only free text ([privacy](#privacy-of-diagnostics)) |
| a command uploads the data to bytebin and answers with a link in chat; one click opens the viewer in the browser of the player's PC | the same flow through a configurable [report publisher](#report-links); the report is encrypted and the key travels only in the link, so the store never sees plaintext |
| upload failure falls back to a local file that the viewer opens by drag and drop | the same fallback, and `file` is the default publisher |
| `activity.json` logs who ran what | every published report and every inspection is logged in an audit log |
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
the replay analysis needs nothing else.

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
  registry. It is small and makes the replay analysis independent of adapter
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
- **Privacy:** see [below](#privacy-of-diagnostics). The schema above is the
  complete list.

### Privacy of diagnostics

`diagnostics.json` and the reports built from it hold only what a finding is
looked up by. They are not anonymous: whoever shares one shares the names in
it.

| Data | In diagnostics and reports |
|---|---|
| player names | kept, as the label of the player's state track |
| world keys | kept, as the label of a world track |
| entity types | kept, as the label of an entity's state track |
| custom names of entities | never: text a player wrote. The label is `Entity`, in a report numbered `Entity 1`, `Entity 2` to keep the tracks apart; the numbers mean nothing outside that report |
| UUIDs of players and entities | never |
| paths on the server | never: findings name files relative to the replay |
| chat, inventories, IP addresses, server configuration values | never |

An entity whose custom name reads like a vanilla type (`minecraft:…`) keeps
it. A report also names the replay's ID.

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
threshold, once per event, as the framework event `PlaybackDiagnostic`
(`STALL`, `SLOW_SEGMENT_LOAD`, `RELOAD_AFTER_EVICTION`). It writes a warning to
the log only when `playback.diagnostics.logAlerts` is on:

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

- `/replay debug` in Replay Studio shows the metrics of the viewer's
  own session; `/replay debug dump` writes them with the snapshot to
  `plugins/ReplayStudio/diagnostics/<session>.json` (permission
  `replay.command.debug`), and `/replay debug report` publishes them as a
  [report](#report-links).
- Crossed thresholds are logged as warnings when
  `playback.diagnostics.logAlerts` is enabled; the events are raised either way.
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

The in-game test of that recording measured them: a 53.8 s stall with
25.6 s buffered ahead that only a seek ended, 10 of 28 segment loads were
reloads 1 to 2 s after an eviction (each 0.6 to 1.8 s, of which 0.25 to
0.8 s inserting into the buffer), and frame queries of 3.6 to 7.5 ms that
grew with the frames in memory. The SHA-256 on cache hits (4 to 10 ms), GC
(405 ms in total) and the outbound queue (peak 18,084, drained) were not
the cause.

### Fixes of #16 (phase 5)

- **Resume:** while buffering, the scheduler asks the buffer itself whether
  enough is loaded ahead, and asks for availability again on every turn,
  instead of waiting for a prefetch that the standing position never
  requests.
- **Segment storage:** a decoded segment is kept whole, with its times for
  a binary search; adding or dropping it touches one entry and a query
  reads only its time range. Frames are accounted with 96 bytes of
  overhead instead of 64.
- **Budget and eviction:** the memory budget belongs to the session and is
  shared by its tracks (default 512 MiB). The segment at the position and
  segments a query waits for are never evicted; a prefetch that does not
  fit is dropped instead of pushing them out.

The same scene played again with the fixes (seek to 30 s, then through the
burst):

| | Before | After |
|---|---|---|
| Stalls | 3, longest 53.8 s, ended only by a seek | 2, longest 1.05 s, the first load after the seek |
| Reloads after eviction | 10 of 28 loads | 1 of 17, overworld, at the seek |
| Insert of a dense segment | 0.25 to 0.8 s | 9 to 44 ms |
| Frame query, median | 3.6 to 7.5 ms | 0.4 ms |
| Frames sent | about 420,000 until a seek freed it | 2.5 million, the whole burst |

Decoding a dense segment still takes 0.3 to 0.9 s on an I/O thread; the
prefetch hides it while playing, so it only shows right after a seek.

## Replay analysis

`replay-analysis` turns a stored replay into a report: what it holds, how
dense it is, whether it is intact. It is a Java library that depends on
`replay-format` only, so the server runs it, and tests can too.

*Implemented in phase 2.* `ReplayAnalyzer` reads a `ReplayDirectory` (the
layout of local storage; a replay in remote storage is fetched into one
first) and returns a `ReplayReport`, written as `report.json` by
`ReplayReportCodec`:

| Part | Content |
|---|---|
| replay, requirements | identity, size, features; format readable, unknown required features, adapter, protocol and payload version it needs |
| recording | the replay's `diagnostics.json`, when it has one |
| per track | kind, label, world and kind of subject ([privacy](#privacy-of-diagnostics)); frames, payload, ticks, peak frames per tick, stored bytes |
| per segment | time range, frames, payload, stored size, ticks, peak frames per tick, measured decode time |
| packets | packet types per track by frames and bytes, named from `diagnostics.json` |
| density | frames, bytes, ticks and peak frames per tick per bucket (default 1 s), empty buckets included |
| verification | sizes and SHA-256 of every file, every artifact decoded, ordinals contiguous, seek points on frame boundaries, equal checkpoint counts across tracks; unlisted files as warnings |

Every file is hashed and every artifact decoded exactly once, one segment in
memory at a time. Damage never stops the analysis: an unreadable artifact
becomes a finding, the rest is still measured. A 206 s test recording with
2.5 million frames and 86 MiB takes about 3 s.

**No command line program.** The value is in the analysis, not in printing
tables: the [viewer](#viewer) shows the report as charts, and
`/replay report <id>` on the server builds it and sends the link, as spark
does (phase 7). A program in another language (Rust, Go, TypeScript) would
need a second implementation of every format version, which the
[format rules](format-versioning.md#rules-for-changes) forbid; a Kotlin
program could not share its code with the server, which loads no Kotlin
runtime. Should an offline use appear (verification in CI), a small Java
entry point on the same `ReplayAnalyzer` covers it.

## Viewer

A web page in the spirit of the spark viewer: it shows reports as charts and
tables and runs entirely in the browser. It is opened from a link in chat
or from a file.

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

> **Implemented** in phase 7b.

The same flow, with three differences: the store is configurable, the store
never sees plaintext, and nothing leaves the server unless the operator
configured it.

```
/replay report <replayId>      or: /replay debug report
  └─ build report ──► gzip JSON ──► encrypt (AES-256-GCM, random key)
                                      └─ store it ──► location
chat:     [Open diagnostics report]  https://<viewer>/#/r/<id>?k=<key>
browser:  the viewer reads the fragment, fetches <store>/<id>, decrypts, renders
```

- **In the API.** `ReplayFramework.diagnostics()` builds and publishes
  reports, so every plugin can offer them. A replay report is built from a
  copy of the replay in a temporary directory, which is removed afterwards;
  one is built at a time.
- **Encryption.** Each report gets its own key. It exists only in the URL
  fragment (`#…`), which browsers never send to a server. The store holds
  ciphertext; whoever has the link reads the report, whoever has only the
  store does not. The viewer decrypts with the browser's Web Crypto API,
  which browsers offer on https and `localhost` only.
- **The store's address is the viewer's configuration**, `bytebinUrl` in
  `viewer-config.json`, and not part of the link, so a link cannot point the
  viewer at another server.
- **Publishers**, chosen by [`diagnostics.publisher`](configuration.md#diagnostics-reports):

  | Publisher | Where the report goes | Use |
  |---|---|---|
  | `FILE` (default) | `plugins/ReplayFramework/diagnostics-reports/….replayreport` | no network; the chat offers the key to copy and, with `viewerUrl`, a link to the viewer, which opens the file by drag and drop |
  | `BYTEBIN` | a [bytebin](https://github.com/lucko/bytebin) store the operator runs | the spark experience: one click in chat |

  A failed upload falls back to a file, like spark. Publishing into the
  artifact storage through pre-signed URLs is postponed. The public spark
  instance is not used: it belongs to spark.
- **File format.** `"RFR1"`, version byte `1`, a 12-byte nonce, then
  AES-256-GCM over the gzipped JSON with magic and version authenticated.
  The key is 32 bytes, written as base64url.
- **Chat message.** Only the sender receives the link or key, with a hover
  text that says what the report contains. How long a store keeps reports is
  its own setting, so the message promises no expiry.
- **Audit.** Every published report is appended to
  `plugins/ReplayStudio/diagnostics/audit.log` with time, sender, kind,
  replay and location, never the key.
- **Permission.** `replay.diagnostics.report`.

A live view like spark's `health` is not part of the first version. With a
bytesocks-compatible relay it could follow the same pattern, with encrypted
rather than only signed updates.

### Report content

| Report | Built by | Content |
|---|---|---|
| Replay report | `/replay report <id>` (`ReplayAnalyzer`) | `diagnostics.json`, segment table, packet histograms, density per second, compatibility, verification |
| Session report | `/replay debug report`, `/replay debug dump` | snapshot and playback metrics of the sender's session at that moment |

A history for session reports (windows over time, stall events, buffer
residency) is not recorded yet and follows later.

Both documents have a JSON schema in
`replay-analysis/src/main/resources/schema/`. It is the one description of
the documents: Java tests validate what the server writes against it,
strictly, and the viewer's TypeScript types and file checks are generated
from it (`bun run generate`). A change that breaks readers raises the
document's `schema`. What a report may contain is listed under
[privacy of diagnostics](#privacy-of-diagnostics). A session report names the
replay ID.

### Views

- **Overview:** environment, limits, compatibility, tracks.
- **Timeline:** frames, bytes and MSPT over recording time, per track,
  with the bursts marked; zoom from the whole replay to single ticks.
- **Segments:** sortable table with frames, sizes, peak frames per tick and
  decode time; outliers highlighted.
- **Packets:** histogram per track and per segment.
- **Playback session:** buffering episodes on the timeline, segment
  residency over time (loads, evictions, reloads), windowed metrics.

### Technology

> **Implemented** in phases 7a and 7b.

- Svelte 5 with TypeScript, built with Vite, run with [Bun](https://bun.sh)
  (`bun install`, `bun run dev`, `bun run build`, `bun test`). The scripts
  force Bun's runtime, so Node is not needed. `bunfig.toml` installs only
  package versions that have been public for a week.
- Charts with [LayerChart](https://layerchart.com) 2, which is built on
  Svelte 5. The report already holds one bucket per second, so a recording
  of an hour is 3,600 points per series; if longer recordings need it, the
  report gets coarser buckets rather than the viewer a Canvas layer.
- The viewer is self-hosted; there is no public instance of the project.
  The build is a static site with relative paths for any web server or
  sub-path. `replay-viewer/Dockerfile` builds a container that serves it
  with Bun, and `replay-viewer/docker-compose.yml` runs it with a bytebin
  store.
- Module `replay-viewer/` with its own `package.json`, outside the Gradle
  build: Java builds do not need Bun. Its checks are `bun run check`,
  `bun test` and `bun run build`.
- Files the viewer opens never leave the browser. It checks each document
  against its schema before it shows it, and names the first field that is
  missing or wrong.

### Editing from the viewer

> **Implemented** in phase 7e: the shared [session](#relay), the editor
> protocol, `/replay edit` and the [view](#editor-view).

Like the web editor of LuckPerms, the viewer edits the **metadata** of a
replay, and no change is written without a confirmation on the server.

```
/replay edit <replayId>          link to the editor, over the relay
  browser: change, Save    ──►   the server validates and holds the change
  browser shows            ◄──   /replay edit apply <code>
/replay edit apply <code>        chat shows old and new values, [Confirm] [Discard]
  [Confirm]                ──►   new metadata revision; the browser hears of it
/replay edit stop
```

- **Access.** Whoever has the link can read the metadata and propose a
  change. Only the sender who started the session, player or console, can
  confirm it, and the permission is checked again then. There are no trusted
  browsers.
- **Codes.** A code confirms exactly one proposed change, once. It has eight
  characters without look-alikes, and case does not matter. A newer proposal
  or the end of the session voids it.
- **Notice.** The sender is told that a browser proposed a change, so that a
  proposal of someone else with the link does not go unnoticed. The notice
  holds no code: only whoever sees the change in the browser knows it.
- **Conflicts.** If the metadata changed since the browser read it, nothing
  is written and the page shows the current state.
- **Fields.** Title, description and the values of registered custom
  metadata keys: strings, numbers, booleans and enumerations get inputs,
  other types are edited as JSON. The codec on the server reads every value,
  and what it made of it is what the proposal and the chat show, because
  codecs can be lenient. A replay with a key that this server has not
  registered cannot be opened, and the command names the keys.
- **History.** Earlier revisions come in pages of 50 and can be taken into
  the form. Values of keys that are no longer registered are marked as not
  readable.
- **Sessions.** One replay per session, off by default
  ([`editor.enabled`](configuration.md#metadata-editor)), with the lifetimes
  of an inspection; four per server and one per sender.
- **Permission and audit.** `replay.command.metadata.write`. The audit log
  records sender, replay, revision and the names of the changed fields, never
  their values.
- **Protocol.** `replay-core/src/main/resources/schema/editor.schema.json`.
  A browser asks for the overview and the history, proposes, and awaits what
  becomes of a proposal. Values of custom keys travel as JSON text, so large
  numbers are not rounded.

#### Editor view

The link opens a page of its own with three areas, in one column on narrow
screens:

- **Metadata.** Title, description and one field per registered key. Strings
  and numbers are typed, booleans and enumerations chosen, other types edited
  as JSON. A value can be added or removed. Changed fields are marked and can
  be reset one by one. **Save** is active only while there is a change and
  nothing is wrong, and the browser asks before the page is left with edits
  that are not written.
- **Change.** The proposal with old and new values, and the
  `/replay edit apply <code>` command to copy. The page then waits and says
  what became of it.
- **History.** The revisions, newest first, loaded in pages. **Take into form**
  fills the form with a revision and saves nothing; values that cannot be read
  stay as they are.

The person's edits are never thrown away. After a conflict, or when the server
refuses a proposal because the metadata moved on, the page loads the current
state, lays the edits over it and marks the fields that changed on the server.
When the connection to the relay is lost, **Reconnect** also resumes waiting
for an open code. When the session ends, the form is locked but can still be
copied from.

## Packet inspector

> **Implemented**: query and decoding in phase 7c; relay, `/replay inspect`
> and the [view](#inspector-view) in phase 7d.

Reports say how many packets a replay holds; the inspector shows single ones:
when each was recorded, of which type, and what it carries.

It is **off by default** (`diagnostics.inspector.enabled`), because packet
contents are exactly what [reports leave out](#privacy-of-diagnostics): chat,
inventories, UUIDs, skins. Only stored replays are inspected, not running
recordings.

### Layers

| Layer | Part |
|---|---|
| `replay-api` | `ReplayDiagnosticsService.inspection()`: open a replay, list the packets of a track by time range and type, look at one. `PacketField` is a tree of names, types and text values that knows nothing about Minecraft |
| `replay-core` | reads only the segments a query needs: at most four per page, two decoded segments in memory, four open inspections |
| adapter | `PacketInspector` decodes a frame with the server's registries. `FieldWalker` walks any object field by field; a `ValueRule` of the version describes what fields would not explain, such as registry references, items, NBT and text |

- **Compatibility.** Fields are decoded only when the active adapter can play
  the replay (same adapter, protocol, payload version and packet registry).
  Otherwise the inspector lists metadata and raw bytes and says why.
- **Registries.** Decoding uses the registries of the inspecting server. With
  other data packs than the recording server's, an entry can resolve to the
  wrong name, or a packet cannot be decoded; its bytes are still shown.
- **Limits.** A field tree is bounded in depth, nodes and text length, and a
  detail holds the first 64 KiB of a payload; both say when something was cut.
- **Scope.** Segment frames are listed; checkpoint frames are not.
- **Access control** is the caller's task, as for reports. The
  [command](#command-and-access) of Replay Studio shows how.

### Relay

The browser reaches the server through a relay that is part of the viewer
service. Server and browser both connect outwards, so no Minecraft server
needs an open port, also in a network of many dynamic servers. The relay and
the encrypted session on it are not specific to the inspector: a session
speaks one protocol, and other browser features can bring their own. The
server finds the relay in its
[`relay`](configuration.md#viewer-and-relay) settings.

```
/replay inspect <replay>
  server  ──wss──▶  relay  ◀──wss──  browser  (link: <viewer>/#/i/<session>?k=<key>)
```

- The relay assigns sessions and forwards messages. It knows no key, reads no
  content and stores nothing. Only servers that know its token
  (`RELAY_TOKEN`) can open a session; without a token it is off.
- It limits the number of sessions, the size of messages (64 KiB from a
  browser, 4 MiB from a server) and the rate of each browser. It does not
  limit how many browsers join a session.
- A reverse proxy in front of the viewer has to pass WebSockets on
  `/relay/`.
- A server serves only the replays its storage reaches; with `LOCAL` storage
  those of its own disk.

### Protocol

The messages are described by
`replay-core/src/main/resources/schema/inspector.schema.json`, from which the
viewer's types and checks are generated. A browser can ask for three things:
the overview, a page of packets and one packet. Nothing it sends changes
anything.

| Layer | Server (`replay-core`) | Viewer (`src/lib/`) |
|---|---|---|
| transport | `RelayConnector`, `WebSocketRelayConnector` | `Socket` |
| encryption | `SecureChannel` | `session/channel.ts` |
| session: browsers, lifetimes, end | `RelaySessions` | `SessionClient` |
| protocol: what can be asked | `SessionProtocol`, here `InspectorProtocol` | `InspectorClient`, types generated from the schema |

- **Encryption.** The link holds a key of 256 bits in its fragment, which no
  server sees. Each connection of a browser exchanges two random salts; from
  key, salts, session and the purpose of the protocol (`inspect`),
  HKDF-SHA256 derives one AES-256-GCM key per direction, so a session of one
  protocol cannot be read as another. The nonce counts the messages and is not sent, so a message that
  is dropped, repeated, reordered or moved to another session does not open.
- **Version.** Every frame starts with the protocol version.
- **Vectors.** Both implementations open the same
  `session-vectors.json`, so they cannot drift apart unnoticed.

### Command and access

`ReplayDiagnosticsService.remoteInspection()` opens sessions. Replay
Studio offers it as:

```
/replay inspect <replayId>      /replay inspect stop
```

- **Access.** Anyone who has the link can read the replay's packets while the
  session lasts. The sender is told about every browser that connects.
  Nothing can be changed here; the [editor](#editing-from-the-viewer) changes
  metadata, with a confirmation by code.
- **Console.** The console may inspect too; the link, key included, is then in
  the server log, and the command says so.
- **Lifetime.** A session ends when no browser connects within one minute,
  one minute after the last browser left, after `idleTimeout` (30 minutes)
  without a request, when the player who started it leaves, with
  `/replay inspect stop` and with the server. A browser counts once it has
  shown that it has the key.
- **Limits.** Four inspections can be open per server, and a sender has one
  at a time.
- **Permission.** `replay.diagnostics.inspect`.
- **Audit.** `plugins/ReplayStudio/diagnostics/audit.log` gets a line when a
  session starts and when it ends, with sender, replay, reason, connections
  and the number of packets whose contents were sent. Never the link or key.

### Inspector view

The link of a session opens its own page in the viewer.

- **Filter.** One track at a time, a range of recording time and the packet
  types to show.
- **Packets.** Time, tick, name, disposition and size, loaded page by page.
  The search for a rare type goes on by itself, shows how far it is, can be
  stopped and asks before it goes on after 25 pages. The list holds at most
  5,000 packets.
- **Detail.** Metadata, the field tree with a search, and the bytes. One
  packet can be copied as JSON; there is no export of the list. A packet that
  cannot be decoded shows why.
- **End.** When a session ends, the page says why and keeps what it loaded.
  After a lost connection it offers to reconnect.
- The link stays in the address bar, so a reload connects again while the
  session lasts.

## Styleguide

The viewer, the desktop program and the in-game messages share one visual
identity. It lives in the viewer, `replay-viewer/src/app.css`, until a
second surface needs it; then the values move into a shared token file.

- **Logo.** An "R" whose stem breaks for a rewind chevron, the skip-back
  symbol of media players, drawn with one stroke width and round ends
  (concept A of the logo study). The accent of the chevron follows the
  theme; the favicon is the mark in white on an accent tile.
- **Theme.** Light and dark, chosen by the system setting or by the theme
  button; surfaces, ink, lines and the accent are CSS custom properties.
- **Data colors.** Track kinds keep one color everywhere, in this order:
  `GLOBAL` blue, `WORLD` orange, `STATE` aqua, `BLOCK_STATE` yellow. The
  order keeps neighbours apart for protanopia and deuteranopia in both
  themes. Status colors (healthy, warning, stall, failure) are reserved and
  always appear with an icon and a label.
- **Chat.** The prefix, colors and hover texts of the in-game messages use
  the accent and the status meanings; Minecraft shows any RGB color, so the
  chat uses colors that reach 4.5:1 on its dark background (phase 7b).

## Desktop program

An offline program opens `.replayreport` files and replay
directories without a browser and without a network, also for replays far
too large for a browser to decode.

| | Kotlin, Compose Multiplatform | Rust, GPUI |
|---|---|---|
| Maturity | desktop declared stable by JetBrains | pre-1.0, breaking changes between versions, tied to Zed |
| Format reader | uses `replay-format` directly on the JVM | must be rewritten in Rust and kept in sync |
| Charts and tables | KoalaPlot (0.x) and own components | gpui-kit components with charts and virtual tables (third party) |
| Distribution | installer with a bundled runtime (larger) | one native binary (small) |
| Styleguide | Kotlin theme from the viewer's colors | the same, in Rust |

**Recommendation: Kotlin with Compose Multiplatform**, because it reads the
format with the code that writes it. A Rust program would carry a second
implementation of every format version, against the rule that readers stay
correct forever.

The web viewer comes first. The desktop program follows it as phase 8 and
reuses what the viewer establishes: the report schemas, the views and the
styleguide tokens. Until then, the web viewer opens report files, which
covers offline use without a second user interface.

## Language

Code that the server loads or that consumers of the API use is Java,
including the new `replay-analysis`. Kotlin is used where a program runs on
its own and shares nothing with the server:

| Module | Language | Reason |
|---|---|---|
| desktop program | Kotlin | new, Compose Multiplatform |
| `replay-analysis`, counters, `ServerLoadProbe`, `ReportPublisher`, `replay-api` | Java | existing modules, loaded by the server; consumers of the API write Java; a second runtime library could clash with other plugins |
| `replay-viewer` | TypeScript | runs in the browser |

Kotlin 2.4 supports Java 26, the project's toolchain.

## Order

The project starts over: existing replays and the catalog are discarded, so
the format changes come first and the reference recording of #16 is
recorded again in the new format, with `diagnostics.json`.

| Phase | Content | Branch | Based on |
|---|---|---|---|
| 0 | This specification | `docs/17-diagnostics-spec` | epic |
| 1 | [Format versioning](format-versioning.md) and recording diagnostics; reset of catalog and storage | `feat/17-format-versioning` | phase 0 |
| 2 | [Replay analysis](#replay-analysis): `ReplayAnalyzer`, `report.json` | `feat/17-replay-analysis` | phase 1 |
| 3 | Dropped: export and import of replays as bundles are not planned | – | – |
| 4 | Playback metrics, stall monitor, flight recorder events | `feat/17-playback-metrics` | phase 1 |
| 5 | Fixes of #16, measured with phases 2 and 4 | `fix/16-dense-playback` | phases 2 and 4 |
| 6 | Dropped: the logo and theme live in the viewer (see [Styleguide](#styleguide)) | – | – |
| 7a | Viewer: overview, timeline, segments, packets, playback session; opens files | `feat/17-diagnostics-viewer` | epic |
| 7b | `/replay report`, encrypted report links (`FILE`, `BYTEBIN`), generated types, container image | `feat/17-report-links` | phases 2, 4 and 7a |
| 7c | [Packet inspector](#packet-inspector): query and decoding | `feat/17-packet-inspector` | phase 7b |
| 7d | Packet inspector: relay and command, then the view in the viewer, as two pull requests | `feat/17-inspector-relay`, `feat/17-inspector-view` | phase 7c |
| 7e | [Editing replay metadata](#editing-from-the-viewer) from the viewer, as three pull requests: shared session, editor on the server, editor view | `feat/17-remote-sessions`, `feat/17-metadata-editor`, `feat/17-editor-view` | phase 7d |
| 8 | Desktop program (Kotlin, Compose Multiplatform); optional | `feat/17-desktop-viewer` | phase 7 |

The diagnostics module is one [epic](../CONTRIBUTING.md#epics): every
phase is its own branch and pull request into `epic/17-diagnostics`, and
`master` receives the epic as a whole once every phase is merged and the
acceptance criteria below hold. A phase whose base is merged starts from
the epic branch; a phase whose base is still open is stacked on it.

## Acceptance

The reference recording of #16 (about 18,000 TNT ignitions from minute 16):

- The report shows the burst in its density and reproduces the segment
  table of #16.
- The playback metrics show the stall in numbers: buffering episodes and
  their length, reloads after eviction, query time of `framesBetween`.
- After the fixes of #16, the playback metrics show the improvement on the
  same recording.
- `/replay debug report` during the burst produces a link that opens the
  session report on another PC.
