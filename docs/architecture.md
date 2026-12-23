# Architecture

Replay Framework is a layered, multi-module Paper integration. The public API
isolates consuming plugins from the packet adapter, artifact format, storage,
and PostgreSQL persistence details.

## Module boundaries

```mermaid
flowchart TD
    plugin["Consuming Paper plugin"] --> api["replay-api<br/>Public Java boundary"]
    api --> runtime["replay-runtime-paper<br/>Paper lifecycle, Guice composition, library loader"]

    runtime --> core["replay-core<br/>Recording, playback, metadata, catalog"]
    runtime --> adapterApi["replay-adapter:api<br/>Shared adapter contract"]
    adapterApi --> paperCommon["paper-common<br/>Argus, definition contracts,<br/>capture, playback, checkpoints"]
    paperCommon --> adapterVersion["paper-&lt;version&gt;<br/>one module per Minecraft version:<br/>its packets, plus the shared<br/>paper-nms sources"]
    paperCommon --> paperNms["paper-nms<br/>the adapter code that is<br/>the same for every version"]
    paperNms --> adapterVersion
    runtime --> format["replay-format<br/>Tracks, segments, indexes, checkpoints, manifests"]
    runtime --> storage["replay-storage:*<br/>Local, S3, SFTP artifacts"]
    runtime --> database["replay-database:postgresql<br/>Catalog, leases, metadata revisions"]

    core --> adapterApi
    core --> format
    core --> storage
    database -->|implements its catalog ports| core
```

Only `replay-api` is an integration dependency. The runtime loads the adapter
of the server's Minecraft version, which also serves its hotfixes, after
checking that the server has everything the adapter uses (see
[how the adapter is chosen](adapters/README.md#how-the-adapter-is-chosen)). It
then constructs the dependency graph with Guice, migrates the database
and publishes a `ReplayFramework` facade to Paper's `ServicesManager`.

### Shared Paper base and version modules

Everything that works the same on every Paper version lives in
`paper-common`, which may use the Paper API and Netty but no Minecraft server
classes. The code that needs them exists once as well, in the module
`paper-nms`. Every version module compiles its sources again, against its own
Paper, and holds itself only what differs: its packets, and the names and
shapes of a few server classes behind the interfaces `AdapterVersion` and
`MinecraftAccess`. The version modules depend on `paper-nms`, never the other
way round.

| `paper-common` package | Owns | Hook `paper-nms` or the version implements |
|---|---|---|
| `argus` | virtual observers, scene merge, sampled state and block states; `GlobalValues`, `WorldScene`, `SubjectStates` and `BlockStates` publish through their own typed sinks | the eye and the platform queries |
| `channel` | the clientbound tap before `packet_handler` and the write anchor behind compression | none |
| `capture` | `PaperCaptureBridge`: the tap, the server hook, capture order, Argus publishing, state routing, failures | `CaptureHooks`: codec, connection identity, Paper's connection hook, the native packets of the server hook |
| `playback` | `PaperPlaybackBridge`, `ViewerOutboundQueue`, `ViewerGate`: lifecycle, frame pipeline, world filter, batching, live isolation | `PlaybackHooks` with `ViewerParts`: codec, rewriter, view reset, an empty scene |
| `content` | `SceneModel`: what the packets of one world say about its entities, players and blocks | `SceneDecoder`; `RecordedContent`, which reads scenes, states and containers without a player connection |
| `checkpoint` | `CheckpointAssembler`: order, validation and numbering of checkpoint packets | `SnapshotSource` and `CheckpointCodec` |
| `packet` | definition base classes, catalogs, recipient copies and state, capture context helpers | the definitions themselves |
| `protocol` | `ProtocolSnapshot` and `PaperPacketRegistry`: compares the packets of the server with the adapter's tables by name and builds the packet registry with the server's IDs | reading the live registries into a `ProtocolSnapshot`; the tables |

Every adapter defines its packets itself: a table per protocol domain names
all of them, and a packet that is read, changed or built has a class in the
version module. The classes have the same names in every version, so the shared
tests run against each adapter, and a drift check reports a change that reached
only one of them. Each adapter lies in a directory of its own in the plugin jar
and is loaded by its own class loader. The [adapter index](adapters/README.md)
lists the versions, the rules for hotfixes and how a version is added.

### Packages of the core

`core.recording` and `core.playback` keep only their service, its lifecycle
and its Guice module at the top. Everything else is in a package named after
what it does, and these packages depend on each other in one direction only.
The `package-info.java` of each says what belongs to it.

| Package | Owns |
|---|---|
| `artifact` | which store holds a replay, and how its files get there and back |
| `recording.session` | starting recordings, their sessions, leases and failures |
| `recording.writer` | the queue and the single writer of a recording: checkpoints, budget, diagnostics |
| `recording.track` | the files of each track and the barriers they share |
| `recording.publication` | sealing a workspace and publishing it as a replay |
| `recording.recovery` | what a stopped server left behind |
| `playback.session` | assembling a playback, its session, events and registry |
| `playback.timeline` | what the viewer sees and when, on one thread per playback |
| `playback.track` | the tracks of the viewed world, buffered and merged into one stream |
| `playback.viewer` | placing the viewer and matching its world |
| `playback.buffer` | decoded segments around the position, in memory |
| `playback.metrics` | the measurements of a session |
| `reading` | opening a replay, and asking it without a viewer |
| `reading.track`, `reading.cache` | the tracks of a stored replay, and their segments on disk |
| `reading.moment` | who and what is in each world at a position, states and containers |

Everybody who reads a stored replay goes through `reading`. `ReplayOpener` opens
it; `ReplayContent` answers what it says at a position, for
[plugins](reading.md) and for `PlaybackScene.moment()`; the packet inspection
reads the tracks of the same `StoredReplay` and needs no adapter for it. Nothing
in `reading` knows of a viewer.

## Recording data flow

```mermaid
flowchart TD
    request["RecordingRequest"] --> catalog["Create catalog row<br/>INITIALIZING"]
    catalog --> setup{"Lease, adapter, and<br/>scope succeed?"}
    setup -->|no| failed["Transition catalog to FAILED"]
    setup -->|yes| register["Register session CaptureSink<br/>(still rejects packets)"]
    register --> activate["Activate session and writer"]

    activate --> watch["Open the Argus watch<br/>eyes on the next server tick"]
    watch --> first{"First checkpoint<br/>succeeds?"}
    first -->|no| failed
    first -->|yes| recording["Transition catalog to RECORDING<br/>with the time of position zero"]
    recording --> capture["Eyes, sampled state, player connections"]
    capture --> router["CaptureRouter validates and fans out<br/>to matching session sinks"]
    router --> queue["Per-session bounded packet queue"]
    queue --> writer["Single virtual writer thread<br/>routes typed targets to tracks; segments,<br/>shared barrier timeline, per-track anchors"]

    writer --> stop{"Manual stop, server shutdown,<br/>or clean budget limit?"}
    stop -->|yes| finalizing["Transition to FINALIZING<br/>Unregister sink and drain queue"]
    finalizing --> prepare["Seal workspace (index, tracks, commit marker),<br/>validate artifacts, build manifest"]
    prepare --> publish["Place in the active store<br/>and publish there"]
    publish --> available["Transition catalog to AVAILABLE"]
    publish -->|storage or database unreachable| retry["Repeat with backoff until the retry window ends;<br/>a restart continues from the seal"]
    retry --> publish

    router -->|adapter or sink failure| failed
    queue -->|byte reservation overflow| failed
    writer -->|write or checkpoint failure| failed
    finalizing -->|corrupt data, or retry window ended| failed
```

The scene of a recording comes from its own [virtual observers](virtual-observer.md):
eyes the server serves like neutral players, merged into one scene per world.
Packets only real players receive, such as sounds and chat, are captured from
their connections by a channel handler at the tail of each connection's
pipeline, which sees every packet object before the server encodes it. The
core routes every captured packet to each matching
recording session, so overlapping scopes remain isolated, and within a session
to one of its [tracks](recording-tracks.md). A bounded queue prevents capture pressure from becoming
unbounded memory use. Segment rotation, checkpoints, and finalization are
internal mechanics; the public `RecordingSession` intentionally exposes only
progress inspection and `stop()`.

Artifacts are not published as playable until the finalizer drains queued data,
writes the required index and manifest, verifies integrity, and completes the
storage publication. Any failure in that chain produces `FAILED` instead of an
available partial recording.

The central `CaptureRouter` does little work because adapter capture
callbacks arrive synchronously on Netty's event loop. It looks up a registered
clientbound packet descriptor, rejects disallowed packets, creates a defensive
captured-packet value, and reads an atomic snapshot of active session sinks.
Registration uses a short lock, but delivery never waits for registration or
another session. A failure in one sink removes and fails only that recording;
the first fatal adapter failure is reported separately for all active sessions.

Each accepted sink owns a bounded multi-producer/single-consumer queue. A
producer reserves the packet payload bytes before publishing its entry, so a
queue overflow cannot be mistaken for a captured packet and is never silently
dropped. Producers never wait for writer capacity. The session instead fails
with `QUEUE_OVERFLOW`, protecting the server from unbounded capture pressure.
One virtual writer thread is the only owner of the session's format writers and
artifact lists; it drains the queue, rotates segments, consumes checkpoint
signals, and seals the artifacts after admission closes.

In the core, the `RecordingCoordinator` owns the registry of active
recordings, shutdown, finalization and the failures that end a recording. A
start runs as a `RecordingInitialization`, one step after the other:
create the catalog row, take the lease, verify the adapter and resolve the
scope, register the session, activate it, start its writer and wait for it. The
writer's first act is the first checkpoint. With it the recording begins: the
catalog moves to RECORDING with the time of position zero, and the start
completes. Whatever ends the session before that fails the start. A recording ends when its
`SessionPacketQueue` closes, whatever ended it: the queue keeps that moment, and
the duration, the metrics, the markers and the barriers follow it. `SceneWatches`
closes the virtual observers of each recording then; `RecordingFailures`
publishes failure events, releases the lease and moves the catalog row to
FAILED. The writer, `RecordingSegmentAppender`, keeps
its tracks in a `TrackSet`, where a track created late gets empty checkpoints
for the earlier barriers, and writes each checkpoint barrier through a
`CheckpointBarrierWriter`, which checks the adapter's capture against its
capture point and the end of the recording before it reaches the tracks.
`CheckpointBase` decides what of a large state a checkpoint stores itself. The
manifest holds the `BarrierTimeline` all tracks share, while each track keeps
only its own segment anchor per barrier. Before the first checkpoint the writer waits for
the scene watch to observe its first tick, so the first barrier already
contains the watch's subjects.

`ReplayFinalizer` publishes a recording that has ended: it seals the
workspace, then uploads, writes the markers and makes the catalog row
AVAILABLE, and repeats that in place until it works or the retry window ends.
`RecordingMaintenance` looks for sealed recordings to continue, expired leases
and old workspaces, on threads of its own.

`ReplayRemoval` is the one way a replay is deleted. It marks the catalog row
`DELETING`, drops what this server keeps of the replay, deletes the files from
the store that holds them and then the row, and publishes `ReplayDeleted`. A
deletion that was interrupted is finished by any server that reaches the
store; the removal never starts one by itself.

What a server keeps of replays besides the catalog and the stores is a
`LocalReplayData`: open playbacks, inspections and browser sessions, what opened
replays keep in memory, cached segments, report files and recording workspaces. `LocalReplays` knows them all
and applies one rule: they go with the replay. A replay deleted here is dropped
at once; every 15 minutes a sweep finds those another server deleted, which are
`DELETING` or unknown to the catalog for an hour. The only exception is a sealed
workspace the catalog does not know: it is a complete recording that exists
nowhere else, so it stays and is reported in the log. Whoever adds something
that outlives a request and belongs to a replay adds it to that list.

## Threads

The public API returns stages where something takes time, because integrations
call it from the server thread. Behind it the core blocks: it runs on virtual
threads and is written as it runs, one step after the other. The classes in
`core.async` carry that:

| Class | Role |
|---|---|
| `Background` | the border: turns blocking work into a stage, and waits for what answers with one, such as the server thread |
| `Parallel` | runs a bounded number of blocking steps at once |
| `Owner`, `OwnerThread` | one thread that owns something nobody else touches, so it needs no locks; others hand it work, and what blocks runs elsewhere and comes back to it |

The storage and catalog ports block. The runtime gives every task a virtual
thread of its own; the resources that need a bound bring it themselves: the
database connection pool, the SFTP connection permits and the S3 client.
Nothing is rejected while the runtime is open, so a slow backend cannot keep
unrelated work, such as a finalization, from running.

## Playback data flow

```mermaid
flowchart TD
    request["PlaybackRequest<br/>replay + Paper viewer"] --> reserve["Reserve one active session<br/>for the viewer UUID"]
    reserve --> validate{"Catalog, manifest, integrity, and<br/>adapter compatibility valid?"}
    validate -->|no| failed["Fail opening or playback session"]
    validate -->|yes| timeline["Create the viewer bridge and a PlaybackTimeline<br/>with a thread of its own"]

    timeline --> route["Rebuild the scene from a checkpoint,<br/>or move it on"]
    route --> playing["Play: show the frames that are due"]
    playing --> bridge["Version-specific Paper rewrite and outbound gate"]
    route --> bridge
    bridge --> viewer["One viewer's client-visible replay state"]

    playing -->|needs data| buffer["Buffer per track: segments around<br/>the position, within the session's budgets"]
    buffer --> cache{"Verified segment<br/>in the disk cache?"}
    cache -->|yes| decode["Decode elsewhere, hand back<br/>to the playback's thread"]
    cache -->|no| fetch["Fetch artifact, verify digest"]
    fetch --> decode
    decode --> playing

    playing -->|send, read, or decode failure| failed
```

Each viewer receives a dedicated session. The playback reads the global
track and the terrain and world tracks of the viewed world; the tracks of
other worlds, subjects and containers are read only when an integration asks
for players or a state. Seeking begins from the nearest checkpoint at or
before the target, then applies the frames through that position.

The Paper adapter owns packet-level viewer isolation. A version catalog binds
every supported PLAY packet to exactly one definition. The definition applies
DROP/BLOCK policy before decode and otherwise owns the validated
decode/read/rewrite/rebuild/encode flow. Rebuilt bytes are written from an
anchor handler directly behind the connection's compression, which skips the
replay gate, the server's encoder and every handler other plugins placed
around it while keeping compression, length framing and encryption.
Application UX remains
outside the framework: integrations decide where a viewer stands, what controls
exist, and when normal player state is restored.

The core talks to a viewer through `PlaybackBridge`, which is made of role
interfaces, each used by the part of the core that needs it:

| Role | Methods | Used by |
|---|---|---|
| `ViewerStream` | handing frames over (`show`, `rebuild`) with the position they serve up to, the shown scene (`ShownScene`), isolation, the outbound queue | `LiveEmission`, `SceneRoute`, `PlaybackTimeline` |
| `ViewerWorld` | choosing the recorded world the viewer watches | `PlaybackTimeline` |
| `ViewerTicking` | the simulation of the viewer's client | `PlaybackTimeline` |
| `ViewerInteractions` | the viewer's clicks on entities and blocks | `SessionAssembly` |

The roles have no default methods, so an adapter states every capability
explicitly, and a new capability becomes a role of its own.

What was recorded is not a matter of a viewer. `ReplayPackets.content()`
understands the frames of a replay without a player connection: the scene of a
world, the state of a subject, the contents of a block and the places a viewer
can be put at. `ReplayAdapter.read()` returns the `ReplayPackets` of one replay.
They hold its decoder, bound to the numbers the replay names, which playback,
`RecordedContent` and packet inspection share.

Playback opening reserves the viewer UUID before asynchronous work begins, so a
viewer cannot acquire two concurrent sessions while catalog and artifact work
is in flight. The runtime then verifies the replay artifact and adapter
boundary, creates the viewer bridge, and registers the session only after that
reservation exists. Terminal cleanup releases the session and viewer
reservation together.

`DefaultPlaybackService` reserves, loads and verifies; a `SessionAssembly`
builds the session in named steps: open the scene tracks and the bridge,
build the timeline, wire up `SubjectStates`, `ContainerStates` and the
interactions, place the viewer, show the beginning, register. `TrackOpener`
opens every track and checks its index, segments and checkpoints;
`TrackReader` then reads it.

A `PlaybackTimeline` belongs to one thread, an `Owner`. Its state is one value
of `PlaybackState`; commands are handed to the thread and take effect in the
order they were given. What blocks, such as reading a scene, loading a segment
or moving the viewer, runs elsewhere and comes back to it. Other threads see
the last view it published, which is replaced as a whole. Around it:

| Class | Role |
|---|---|
| `SceneRoute` | decides whether a seek rebuilds the scene or moves it on, and shows it |
| `LiveEmission` | shows the frames that are due while the replay plays |
| `PlayedTracks`, `BufferedTrack` | the played tracks merged into one stream, each with its buffer |
| `PlaybackBuffer`, `PrefetchPlanner` | which segments of a track are in memory, and which are loaded next |
| `StateTracks`, `PositionReader` | reading a track at a position when somebody asks |

`DiskSegmentCache` serves only complete, integrity-checked immutable segments:
a cache miss fetches to an inflight path, verifies the digest, then atomically
promotes a cacheable result. Callers that want the same segment share its
download. A segment is held for whoever uses it, so it cannot be evicted
meanwhile. Each replay has a directory of its own, `segments/<replayId>/`, so
its segments can be removed with it. The disk is the cache's only source: when
the cache is created it indexes `segments/` by modification time, removes
leftovers and foreign files and evicts down to the budget; a hit refreshes the
file's time, so the eviction order survives a restart.

## Catalog and metadata

PostgreSQL is the source of truth for replay lifecycle state, fixed replay
fields, typed metadata JSON, revision history, and recording leases. The
stores are the source of replay payload bytes. The catalog row of a replay names
the store that holds it by the identity the store carries in its `store.json`.
`ReplayStores` resolves that identity to one of the configured stores, and every
reader, report and deletion goes through it and asks the store itself. Only a
list may take an answer of the last seconds; the active store only matters when
a sealed recording is placed, right before its first file is written.

A storage module brings a `StorageProvider`: the type name, the schema of its
settings and how to open a store. The runtime finds providers through
`META-INF/services` in the framework's own jar, as it finds the adapters, and
knows none of them by name. Another kind of storage is a module with a provider
that passes `ReplayStorageContract`, and one line in the build of the runtime.
Providers of other plugins are not loaded.

Metadata values are registered at runtime through typed keys. The core owns
conversion between typed API values and JSON; the repository owns the atomic
database transaction. The replay row holds the current state. Every committed
change adds an immutable row to `metadata_revision` with the state it replaced,
so no state is stored twice, and the one the recording left stays readable as
revision zero. What a running recording writes itself, its markers, changes the
current state without a revision. A change is computed from the row while the
transaction holds it, so markers and mutations cannot overwrite each other.

## Lifecycle ownership

The Paper runtime is the only component that creates, installs, and shuts down
the framework facade. During shutdown it stops new recordings, attempts clean
recording finalization, closes playback sessions, releases leases, and then
closes shared cache, storage, and database resources in dependency order.

Consuming plugins must not create their own runtime graph. They should close
the viewer sessions they own while handling their own Paper plugin shutdown.

### Plugin ownership

Everything a plugin hands to the framework names that plugin: metadata keys,
marker kinds and event subscriptions. When the plugin has finished disabling,
the framework releases all of it, so that a new instance of the plugin can
register the same names and the old classes can be collected.

## Intentional limitations

- The framework records raw Minecraft network packets, not a standardized video
  or cross-version replay format.
- Only Minecraft versions with an adapter are supported (see the
  [adapter index](adapters/README.md)). Further versions are added as
  separate adapters on the shared version contract.
- There is no HTTP or REST API.
- There is no framework-owned GUI, hotbar, command tree, resource pack, or
  player-state policy.
- Replays require both compatible stored artifacts and a compatible adapter to
  be played safely.
