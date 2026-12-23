# Diagnostics

Diagnostics help developers understand a replay: how it was recorded, what
it contains and how its playback behaves. Everything is derived from data
the framework already has: packets, segments and counters. Nothing is
reconstructed from Bukkit events. The files it adds follow the rules of
[format versioning](format-versioning.md).

| Piece | What | Where |
|---|---|---|
| [Recording diagnostics](#recording-diagnostics) | `diagnostics.json` written with every replay | `replay-core`, `replay-format` |
| [Playback diagnostics](#playback-diagnostics) | counters, rolling windows, stall monitor, JFR events per session | `replay-api`, `replay-core` |
| [Replay analysis](#replay-analysis) | report of a stored replay: contents, density, integrity | `replay-analysis` |
| [Reports and the viewer](#reports-and-the-viewer) | publishing reports as encrypted links or files; editing metadata from a browser | `replay-api`, `replay-core`, `replay-viewer` |
| [Packet inspector](#packet-inspector) | single packets of a stored replay: metadata and decoded fields | `replay-api`, `replay-core`, adapters |

## Recording diagnostics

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
  "packets": [ { "id": 99, "name": "set_entity_motion", "disposition": "STATEFUL", "capturedFromTraffic": true } ],
  "tracks": [
    {
      "id": 1, "kind": "replay:world", "label": "minecraft:overworld",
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
    "outOfScope": 0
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
  JARs. `capturedFromTraffic` says whether capture takes a type from what the
  server sends: `false` for connection-control, unsupported and discarded
  viewer-local packets. The analysis warns when a segment of a scene or global
  track contains such a frame. Checkpoints and the tracks of subjects and containers may: the adapter
  builds their packets from what it reads itself.
- **`tracks`**: frames, payload bytes and the peak frames per server tick per
  track and per segment, the stored size of every segment file, the number
  of checkpoints, and the ten packet types with the most frames. `kind` is
  the type of the [track](recording-tracks.md#track-types), such as
  `replay:terrain`.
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
| player names | kept, in the name of the player's track |
| world keys | kept, in the names of the world's tracks |
| entity types | kept, in the name of an entity's track |
| custom names of entities | kept, in the name of the entity's track. This is text a player wrote: share a report only where that is acceptable |
| UUIDs of players and entities | never |
| paths on the server | never: findings name files relative to the replay |
| chat, inventories, IP addresses, server configuration values | never |

A report also names the replay's ID.

Tracks are named by one rule, the same in reports, diagnostics and the
inspector: a player by its name (`Steve`), an entity by its type
(`Chest Minecart`; `Chest Minecart 1`, `Chest Minecart 2` when a replay has
several that nobody named), a named entity by both (`Rudi (Horse)`), a world
by its name (`Overworld`, `The Nether`, `The End`; other keys such as
`mymod:caves` stay as they are). The numbers mean nothing outside that
report.

### Cost

Per frame: a few increments, two of them in arrays indexed by packet ID, and
a comparison of the server tick. Per segment and per window: one small
object. No allocation per frame.

## Playback diagnostics

`PlaybackMetricsRecorder` in
`core.playback.metrics` measures one session. The playback path reports to
it through `PlaybackObserver` (segment loads and evictions from
`PlaybackBuffer`, frame queries and emission from `LiveEmission`, status
changes from the timeline); code without a session uses
`PlaybackObserver.NONE`.

### Metrics

`PlaybackSession.metrics()` returns a read-only `PlaybackMetrics` record,
like `RecordingSession.metrics()` does for recordings. Counters run since
the session opened; values marked *window* are also given over the last 10
seconds and the last minute with count, min, median, 95th percentile and
max.

| Group | Values |
|---|---|
| Buffering | episodes, **stalls** (episodes that interrupted playing, as opposed to seeks), total time, longest episode, the running episode |
| Segments | loads, of them fetched from storage, evictions, **reloads after eviction**; load, decode and insert time *window* |
| Buffer | resident segments, resident frames, accounted bytes and budget, over every buffer of the session |
| Emission | frames sent, frames per second over 10 s, **query time of the frames due** *window*, lag of the last frame sent behind the position |
| Outbound | operations waiting for the viewer's connection now and at most, from `ViewerStream.outboundBacklog()` (the Paper bridge reports its `ViewerOutboundQueue`) |
| GC | collections and collection time of the server while the session was open |

Timing is measured per segment and per query, never per frame. A window
keeps the samples of the last minute in a ring of 65,536; a distribution is
computed only when `metrics()` is called.

### Stall monitor

The stall monitor reports single events above a threshold, once per event, as the framework event `PlaybackDiagnostic`
(`STALL`, `VIEWER_STALL`, `SLOW_SEGMENT_LOAD`, `RELOAD_AFTER_EVICTION`). It writes a warning to
the log only when `playback.diagnostics.logAlerts` is on:

- `STALL`: playing waited for replay data longer than `stallThreshold`
  (default 1 s);
- `VIEWER_STALL`: playing waited longer than `stallThreshold` for the
  viewer's connection, which fell more than `maximumOutboundDelay` behind;
- `SLOW_SEGMENT_LOAD`: a segment load took longer than `slowLoadThreshold`
  (default 250 ms);
- `RELOAD_AFTER_EVICTION`: a segment was loaded again less than
  `reloadWindow` (default 5 s) after it was evicted.

An event carries its kind and duration and no text. The kind alone says what
happened; the measurements around it are in `PlaybackSession.metrics()` and
in the flight recorder events below, which hold the segment, its sizes and
its load times.

The thresholds are set in `config.json` under `playback.diagnostics`
(see [configuration](configuration.md#playback-resources)).

### Flight recorder events

Every load, eviction and buffering episode is also a JDK Flight Recorder
event in the category *Replay Framework*: `dev.voldechse.replay.SegmentLoad`
(with cache, decode and insert time), `…Buffering` (with its cause, `DATA` or `VIEWER`), `…Eviction`, and
`…FrameQuery` for queries of 5 ms or more. They cost nothing while no
recording runs and can be inspected next to GC and thread data in JDK
Mission Control.

### Access

- `/replay debug` in Replay Studio shows the metrics of the viewer's
  own session; `/replay debug dump` writes them with the snapshot to
  `plugins/ReplayStudio/diagnostics/<session>.json` (permission
  `replay.debug`), and `/replay debug report` publishes them as a
  [report](#report-links).
- `/replay debug recording` shows what recording handled silently since the
  server started: repeated lease renewals, marker writes and publications, and
  packet errors that failed the recordings running at that moment, with the
  latest incident (`ReplayDiagnosticsService.recordingIncidents()`).
- Crossed thresholds are logged as warnings when
  `playback.diagnostics.logAlerts` is enabled; the events are raised either way.
- On session close, a one-line summary is logged when
  `playback.diagnostics.logOnClose` is enabled.

## Replay analysis

`replay-analysis` turns a stored replay into a report: what it holds, how
dense it is, whether it is intact. It is a Java library that depends on
`replay-format` only, so the server runs it, and tests can too.

`ReplayAnalyzer` reads a `ReplayDirectory` (the
layout of local storage; a replay in remote storage is fetched into one
first) and returns a `ReplayReport`, written as `report.json` by
`ReplayReportCodec`:

| Part | Content |
|---|---|
| replay, requirements | identity, size, features; adapter, protocol and payload version it needs |
| recording | the replay's `diagnostics.json`, when it has one |
| per track | kind, name, world and kind of subject ([privacy](#privacy-of-diagnostics)); frames, payload, ticks, peak frames per tick, stored bytes |
| per segment | time range, frames, payload, stored size, ticks, peak frames per tick, measured decode time |
| packets | packet types per track by frames and bytes, named from `diagnostics.json` |
| density | frames, bytes, ticks and peak frames per tick per bucket (default 1 s), empty buckets included |
| verification | sizes and SHA-256 of every file, every artifact decoded, ordinals contiguous, anchors on frame boundaries and consistent with the checkpoint files and segment headers, equal anchor counts across tracks, everything a checkpoint takes from its base, scene and global segment frames of a packet type the adapter never takes from traffic; unlisted files as warnings |

A scene or global segment frame of a packet type whose diagnostics entry has
`capturedFromTraffic: false` produces one warning per track and packet type.
Checkpoints and the tracks of subjects and containers are not warned about. Diagnostics from before the field existed
leave it unknown and are not warned about.

Every file is hashed and every artifact decoded exactly once, one segment in
memory at a time. Damage never stops the analysis: an unreadable artifact
becomes a finding, the rest is still measured. A 206 s test recording with
2.5 million frames and 86 MiB takes about 3 s.

`/replay report <id>` builds the report on the server and sends a link to it; the
[viewer](#reports-and-the-viewer) shows it as charts and tables. There is no
command line program: a reader in another language would need a second
implementation of every format version, which the
[format rules](format-versioning.md#rules-for-changes) forbid.

## Reports and the viewer

A report reaches the viewer through a link in chat or through a file. The
viewer is a web page that runs entirely in the browser and is self-hosted;
there is no public instance. Its views are described in the
[viewer documentation](../replay-viewer/docs/views.md).

### Report links

The store is configurable, it never sees plaintext, and nothing leaves the
server unless the operator configured it.

```
/replay report <replayId>      or: /replay debug report
  └─ build report ──► gzip JSON ──► encrypt (AES-256-GCM, random key)
                                      └─ store it ──► location
chat:     [Open diagnostics report]  https://<viewer>/report/<id>#k=<key>
browser:  the page reads the fragment; the viewer's server fetches <store>/<id>;
          the browser decrypts and renders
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
- **The store's address is the viewer's configuration**, `BYTEBIN_URL`, and
  not part of the link, so a link cannot point the viewer at another server.
  The browser never talks to the store: the viewer's server fetches the
  encrypted bytes and passes them on, so the store needs no CORS settings and
  its address stays private.
- **Publishers**, chosen by [`diagnostics.publisher`](configuration.md#diagnostics-reports):

  | Publisher | Where the report goes | Use |
  |---|---|---|
  | `FILE` (default) | `plugins/ReplayFramework/diagnostics-reports/<replayId>/….replayreport` | no network; the chat offers the key to copy and, with `viewerUrl`, a link to the viewer, which opens the file by drag and drop |
  | `BYTEBIN` | a [bytebin](https://github.com/lucko/bytebin) store the operator runs | a link in chat that opens the viewer |

  A failed upload falls back to a file. Files are deleted with their replay.
- **File format.** `"RFR1"`, version byte `1`, a 12-byte nonce, then
  AES-256-GCM over the gzipped JSON with magic and version authenticated.
  The key is 32 bytes, written as base64url.
- **Chat message.** Only the sender receives the link or key, with a hover
  text that says what the report contains. How long a store keeps reports is
  its own setting, so the message promises no expiry.
- **Audit.** Every published report is appended to
  `plugins/ReplayStudio/diagnostics/audit.log` with time, sender, kind,
  replay and location, never the key.
- **Permission.** `replay.report`.

### Report content

| Report | Built by | Content |
|---|---|---|
| Replay report | `/replay report <id>` (`ReplayAnalyzer`) | `diagnostics.json`, segment table, packet histograms, density per second, compatibility, verification |
| Session report | `/replay debug report`, `/replay debug dump` | snapshot and playback metrics of the sender's session at that moment |

Both documents have a JSON schema in
`replay-analysis/src/main/resources/schema/`. It is the one description of
the documents: Java tests validate what the server writes against it,
strictly, and the viewer's TypeScript types and file checks are generated
from it (`bun run generate`). A change that breaks readers raises the
document's `schema`. What a report may contain is listed under
[privacy of diagnostics](#privacy-of-diagnostics). A session report names the
replay ID.

### Editing from the viewer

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
  metadata keys. The server describes the type of every key from its codec
  ([shapes](../replay-document/README.md#shapes)), so the page offers an input
  for each part of a value and a value stays editable as JSON; a type without a
  description is edited as JSON only. The codec on the server reads every value,
  and what it made of it is what the proposal and the chat show, because
  codecs can be lenient. A replay with a key that this server has not
  registered cannot be opened, and the command names the keys.
- **History.** Earlier revisions come in pages of 50, down to revision 0, the
  state the recording left, and can be taken into the form. Values of keys that
  are no longer registered are marked as not readable.
- **Sessions.** One replay per session, off by default
  ([`editor.enabled`](configuration.md#metadata-editor)), with the lifetimes
  of an inspection; four per server and one per sender.
- **Permission and audit.** `replay.metadata.write` and, because the editor
  shows every value, `replay.metadata.read`. The audit log
  records sender, replay, revision and the names of the changed fields, never
  their values.
- **Protocol.** `replay-core/src/main/resources/schema/editor.schema.json`.
  A browser asks for the overview and the history, proposes, and awaits what
  becomes of a proposal. Values of custom keys travel as JSON text, so large
  numbers are not rounded.

## Packet inspector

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
| `replay-core` | reads only the segments a query needs, through the reader and the disk cache of every other replay: at most four per page, two decoded segments in memory, four open inspections |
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

The browser reaches the server through a relay, which is part of the viewer
and answers on its address below `/relay/`. Server and browser both connect outwards, so no Minecraft server
needs an open port, also in a network of many dynamic servers. The relay and
the encrypted session on it are not specific to the inspector: a session
speaks one protocol, and other browser features can bring their own. The
server finds the relay in its
[`relay`](configuration.md#viewer-and-relay) settings.

```
/replay inspect <replay>
  server  ──wss──▶  relay  ◀──wss──  browser  (link: <viewer>/inspect#k=<key>)
```

- The relay forwards messages between a server and the browsers of its
  session. It knows no key, reads no content and stores nothing.
- **Servers.** Only a server that has the token of the relay (`RELAY_TOKEN`)
  can open a session. The relay asks each connection with a random value, and
  the server answers with an HMAC-SHA256 over it and the session. The token
  itself is never sent, and an answer that was overheard fits no other
  connection.
- **Browsers.** The key in the link is the only way to a session. Where the
  session is found at the relay is derived from the key, on both sides, so the
  link holds nothing else, and the server never hears of a connection without
  the key. No address of a page tells a session: neither the logs of the viewer
  nor the preview of a chat learns one. The log of a proxy can show where a
  running session is found at the relay, but the key does not follow from it.
- **Limits.** The relay limits the number of sessions, the size of messages
  (64 KiB from a browser, 4 MiB from a server) and the rate of each browser.
  How many browsers join a session is up to those who have its link.
- The relay is off without a `RELAY_TOKEN`; the viewer then shows reports and
  files only. A reverse proxy in front of the viewer has to pass WebSockets on
  ([https](../replay-viewer/README.md#https)).
- A server serves only the replays in the [stores](configuration.md#stores) it
  lists; with a `local` store those of its own disk.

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
  key, salts and the purpose of the protocol (`inspect`), HKDF-SHA256 derives one AES-256-GCM key per direction, so a session of one
  protocol cannot be read as another. The nonce counts the messages and is not sent, so a message that
  is dropped, repeated, reordered or moved to another session does not open.
- **Version.** Every frame starts with the protocol version.
- **Vectors.** Both implementations open the same `session-vectors.json`, find
  the same session for its key and give the same proof to the relay, so they
  cannot drift apart unnoticed.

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
- **Permission.** `replay.inspect`.
- **Audit.** `plugins/ReplayStudio/diagnostics/audit.log` gets a line when a
  session starts and when it ends, with sender, replay, reason, connections
  and the number of packets whose contents were sent. Never the link or key.
