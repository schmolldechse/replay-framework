# Recording

The public recording API creates an isolated replay session. A request defines
what should be captured; the runtime resolves Paper worlds and chunks, opens
the recording's [virtual observers](virtual-observer.md), writes raw packet
frames and checkpoints into [tracks](recording-tracks.md), and publishes a
replay only after finalization succeeds.

```java
RecordingRequest request = RecordingRequest.builder(framework.defaults())
        .title("Tournament final")
        .description("Round three, north arena")
        .scope(scope)
        .capturePolicy(policy)
        .participants(Set.of(player.getUniqueId()))
        .build();

framework.recordings().start(request).thenAccept(session -> {
    // Store session.id() or session.replayId(); do not block this callback.
});
```

`RecordingService.start(...)` returns a `CompletionStage<RecordingSession>`.
The session is available only after the runtime has created the catalog entry,
resolved the capture scope, installed its sink, taken the first checkpoint and
reached `RECORDING`.

## Define the capture scope

`RecordingScope` is a platform-neutral description of worlds and inclusive
block cuboids. It does not load worlds or chunks by itself.

An arena that is recorded whether players are in it or not:

```java
Key world = Key.key("minecraft:overworld");
RecordingScope arena = RecordingScope.builder()
        .addRegion(new CuboidRegion(
                world,
                new BlockPosition(-128, 60, -128),
                new BlockPosition(128, 180, 128)))
        .chunkLoadingPolicy(ChunkLoadingPolicy.PRELOAD_SCOPE)
        .build();
```

A survival session that follows its players through every dimension:

```java
RecordingScope survival = RecordingScope.builder()
        .addWorld(Key.key("minecraft:overworld"))
        .addWorld(Key.key("minecraft:the_nether"))
        .addWorld(Key.key("minecraft:the_end"))
        .chunkLoadingPolicy(ChunkLoadingPolicy.LOADED_ONLY)
        .build();
```

- `CuboidRegion` values are inclusive, axis-aligned regions. `min` must not
  exceed `max` on any axis.
- World keys limit the recording to those worlds.
- An empty scope records every world.
- `PRELOAD_SCOPE` requires at least one region. It makes every checkpoint load,
  and generate where they are missing, the chunks it covers;
  `LOADED_ONLY` checkpoints contain only chunks that are already loaded. See
  [checkpoints](#checkpoints).

The scope decides where the recording's [eyes](virtual-observer.md) stand:

| Scope | Eyes | What the replay contains |
|---|---|---|
| regions | a lattice of fixed eyes per region | the regions plus the margin the eyes see, whether players are there or not |
| worlds | one companion per followed player, plus fixed eyes for any regions | what the followed players saw, in every listed world they enter |
| empty | one companion per followed player | the same, in every world |

Fixed eyes keep their regions loaded and simulated for the whole recording.
Companions load nothing their players would not load.

A region recording contains everything its eyes receive, not only the blocks
inside the cuboid; see [the watch is the boundary](virtual-observer.md#the-watch-is-the-boundary).
The scope is not a viewer location, a teleport target, or a player permission
boundary.

## Select participants

`RecordingRequest.participants(...)` accepts player UUIDs for the replay's
selected participants. In a scope that follows players, the participants are
the players it follows: each gets a companion eye, and the replay covers the
areas they are in. An empty set follows every player in the recorded worlds.

A non-empty set is not a filter on what is visible. Other players and entities
near a participant are recorded with the scene, because a replay without them
would be incomplete. In a region-only scope the fixed eyes decide the area and
participants change nothing. The catalog does not store them: to find replays
by player, keep the players in a [metadata key](metadata.md) of your own.

## Configure the observers

`RecordingOptions.observers(...)` sets how the eyes behave: how long a
companion stays after its player logged out, the largest view distance of a
fixed eye, budgets for eyes and companions, and how often entity inventories
are read. All budgets are unlimited by default.

A recording takes the sidebar, the objective of the player list, the
objective below the names and the teams from the main scoreboard.
`RecordingOptions.scoreboard(ScoreboardSource.ofPlayer(uuid))` takes them
from the board that player sees instead, for servers that give every player
a board of their own. Of the sidebar the fifteen lines a client shows are
recorded, of the player list the scores of every player, below the names the
scores of the players in the scene. Teams are recorded with their members
that are in the scene or a line of the sidebar, so a sidebar keeps the text
its lines take from teams. Sidebars of a team colour are not recorded: the
viewer is in no team of the replay. A sidebar that a plugin sends as packets
of its own, without a scoreboard, belongs to the players it is sent to and
is not recorded.

```java
RecordingOptions options = RecordingOptions.builder()
        .checkpointInterval(Duration.ofSeconds(30))
        .observers(ObserverOptions.builder()
                .gracePeriod(Duration.ofSeconds(10))
                .maxCompanions(40)
                .build())
        .build();
```

A region that needs more fixed eyes than `maxEyesPerRegion` fails the start
of the recording. Players beyond `maxCompanions` are not followed and are
reported in the server log. The options are described in detail under
[options and budgets](virtual-observer.md#options-and-budgets).

The contents of filled maps are part of the scene when the map is in an item
frame, on an entity or in the inventory of a player, an entity or a block
inside the recorded area. They are read once per second, drawn as the server draws them for a player, so pictures that a
plugin's `MapRenderer` paints are recorded too. A renderer that draws per
player draws for a neutral observer that sees what a new player would. In playback a replay map has an ID of its own, so the viewer's own
maps are never changed.

## Configure packet capture

`CapturePolicy` controls public, per-recording choices. Independently of the
policy, every packet definition declares one capture disposition:

- `SCENE` packets enter the scene,
- `RECIPIENT_STATE` packets enter the track of the receiving player,
- `CONFIGURABLE` packets are captured only when the policy allows them,
- `DISCARD` packets are connection-control, unsupported or viewer-local data
  and never become recording data.

The adapter therefore rejects connection-control, unsupported, viewer-local
and non-recipient-state packets before a recording sees them, regardless of
the policy.

`RECIPIENT_STATE` packets have no position of their own. In a region scope,
capture places them at the recipient's latest player anchor, sampled by Argus
each server tick. The anchor is at most one tick old; a recipient outside the
watch's coverage, or without an anchor yet, is not recorded.

```java
CapturePolicy policy = CapturePolicy.builder()
        .includeChat(false)
        .allowCustomPayload(Key.key("my_plugin:replay_marker"))
        .excludePacketCategory(CapturePolicy.PacketCategory.CONFIGURABLE)
        .build();
```

Available packet categories are `STATEFUL`, `EPHEMERAL`, and `CONFIGURABLE`.
Chat is included by default and may be filtered with `chatFilter(...)`. The
predicate is called on normalized chat text, so it must be non-blocking and
must not perform database, network, or Bukkit operations. Plugin channel
messages (`custom_payload`) are never recorded: they belong to a plugin and
its client.

Only public chat is recorded: a message counts as public when every online
player received it, such as a message to all players, a death, join, quit or
advancement message. The protocol does not tell a message for everyone from
one a plugin sent to a group, so staff, party and team chat, whispers and
command feedback are not recorded, and neither is any chat while fewer than
two players are online. A plugin that sends one text to every online player
one by one is recorded as a broadcast. See the
[capture source policy](capture-source-policy.md#chat).

Sounds, local level events, block events and block-breaking progress come from
the server hook, so a sound a plugin plays for one player is not recorded. If
the hook cannot be loaded, recordings have none of them.

## Set budgets and checkpoints

`ReplayBudget` separates required structural limits from optional session
limits. `maxSegmentBytes` is mandatory and rotates the uncompressed packet
stream into manageable segments. Optional limits include segment duration,
total duration, total bytes, packets, segments, and queue bytes.

```java
ReplayBudget budget = ReplayBudget.builder()
        .maxSegmentBytes(64L * 1024 * 1024)
        .maxSegmentDuration(Duration.ofSeconds(30))
        .maxDuration(Duration.ofMinutes(10))
        .maxQueueBytes(32L * 1024 * 1024)
        .build();

RecordingOptions options = RecordingOptions.builder()
        .checkpointInterval(Duration.ofSeconds(30))
        .build();
```

All configured durations and numeric limits must be positive. If no
per-session limit is needed, begin with `framework.defaults()` and adjust only
the relevant fields. The checkpoint interval controls how frequently the
runtime takes a replayable world snapshot; checkpoints make restart and seeking
possible without replaying the entire recording from time zero.

Reaching a configured duration, byte, packet, or segment limit is a clean
completion, not an error. The result is finalized as `AVAILABLE` with the
corresponding completion reason.

## Monitor and stop a session

`RecordingSession` is the sole public mutable recording handle. It exposes
point-in-time metrics, one lifecycle operation, `stop()`, and `completion()`,
which completes when the recording is `AVAILABLE` or `FAILED`, however it got
there.

```java
RecordingSession session = /* result of start(...) */;

RecordingSession.Metrics metrics = session.metrics();
logger.info("Captured " + metrics.packetCount() + " packets");

session.stop().thenAccept(terminal -> {
    if (terminal.status() == RecordingStatus.AVAILABLE) {
        // terminal.replayId() may now be opened for playback.
    } else {
        terminal.failureCode().ifPresent(code -> logger.warning(code.name()));
    }
});
```

`stop()` requests manual finalization. Repeated calls share the same result and
never start a second finalizer. A replay may be opened only when its terminal
recording status is `AVAILABLE`.

A recording ends only through `stop()`, a budget limit, a failure or the
server shutting down. A participant who leaves the server does not end it:
the recording keeps running. Whether a leave should end a recording is the
integration's decision; stop it from your own `PlayerQuitEvent` handler if
so. Playback differs here: the framework closes a viewer's playback when they
leave ([why a session ended](playback.md#why-a-session-ended)).

The moment a recording ends is the end of the replay. The replay holds
everything that was captured before that moment and lasts until then, even if
nothing happened in the scene at the end. No checkpoint lies after the end: one
that is still being taken when the recording ends is left out, and a seek to the
end starts from the checkpoint before it.

## Mark points in time

A marker is a point on the timeline of a replay, such as a kill, a round
start or a goal. It carries data of a kind you define, the way a metadata key
carries a value.

```java
record Kill(UUID killer, UUID victim, String weapon) {}

MarkerKey<Kill> KILL = MarkerKey.of(Key.key("my_plugin", "kill"), Kill.class);
framework.markers().register(plugin, KILL);   // so that the editor can show its fields

session.mark(KILL, new Kill(alice, bob, "bow"));
session.mark(KILL, new Kill(alice, bob, "bow"), "<gradient:red:gold>");
session.mark();                 // a point without data
```

- The time is the one of the recording when `mark(...)` is called.
- The data is written by the codec of the key, which is a record codec unless
  you pass your own. It must encode to an object, and the fields `at`, `type`
  and `style` belong to the marker.
- The optional style is [MiniMessage](https://docs.advntr.dev/minimessage/)
  that colours the marker in the Studio playback overlay. Only the tags that
  colour (colours, gradients, rainbow, transition) are read, and the first
  colour is used; any other tag is ignored.
- `mark(...)` returns a `MarkResult`: `KEPT`, or why the marker was not kept:
  `NOT_RECORDING` when the recording is not running, `LIMIT_REACHED` when the
  replay already has 1,024 markers, `TOO_LARGE` when the data is longer than
  4,096 characters as JSON.
- Markers are written to the metadata while the recording runs, as the value
  `replay:markers` (`ReplayMarkers.KEY`). Markers set in quick succession share
  one write, and a failed one is repeated. They are part of what the recording
  leaves, so they add nothing to the [history](metadata.md#audit-history); a
  later change to them does. A replay that fails, or whose server crashes, keeps
  the markers that were written. The seal holds them too, and publication writes
  them once more; writing the same markers again changes nothing.
- A marker of a kind nobody has registered, for instance because its plugin
  was removed, stays in the replay and appears in the editor as plain fields.

Read them back with `metadata.value(ReplayMarkers.KEY)` and
`marker.data(KILL)`. They can be edited like any metadata, with the usual
revision checks.

## Lifecycle and integrity

The recording state machine is owned by the runtime:

```mermaid
flowchart LR
    initializing["INITIALIZING"] -->|"catalog, lease, scope, sink registration<br/>and first checkpoint succeed"| recording["RECORDING"]
    initializing -->|"initialization or shutdown failure"| failed["FAILED"]

    recording -->|"manual stop, clean budget limit,<br/>or normal server shutdown"| finalizing["FINALIZING"]
    recording -->|"queue overflow, adapter/sink failure,<br/>or unrecoverable runtime error"| failed

    finalizing -->|"queue drained, artifacts validated,<br/>published, and catalog committed"| available["AVAILABLE"]
    finalizing -->|"corruption, storage, database,<br/>or finalizer failure"| failed

    available -->|"delete requested"| deleting["DELETING"]
    failed -->|"delete requested"| deleting
```

- `INITIALIZING`: catalog creation, scope resolution, capture preparation and
  the first checkpoint.
- `RECORDING`: the recording runs. The catalog's start time is position zero of
  the replay ([from a time to a position](reading.md#from-a-time-to-a-position)).
- `FINALIZING`: capture has stopped; queues are drained, the workspace is
  sealed, and the artifact is published from the seal. An unreachable storage
  or database does not end this state: the publication is repeated for up to
  `recording.publishRetryWindow`.
- `AVAILABLE`: artifact and catalog are ready for playback.
- `FAILED`: the replay is not playable. Inspect `failureCode()` and the safe
  diagnostic description. It can be deleted and keeps its failure while it is
  `DELETING`.
- `DELETING`: the catalog entry and artifact are being removed. When the store
  fails meanwhile, the replay stays in this state until a server that reaches
  the store finishes the deletion ([catalog ownership](metadata.md#catalog-ownership)).

Queue overflow, adapter failure, a lost lease, corruption, an incompatible
adapter, an internal failure, an interrupted server, or a storage or database
that stayed unreachable for the whole retry window may produce `FAILED`. A
packet that cannot be captured fails the recordings running at that moment; the
capture bridge stays installed and later recordings are not affected. The
runtime does not publish a partial replay as available. During normal server
shutdown it first attempts clean finalization; a shutdown timeout fails the
recordings that are still being written. A recording that is already sealed
keeps its workspace and its `FINALIZING` row, and the next start publishes it.

## Internal recording pipeline

`start(...)` returns at once; the start itself runs on a virtual thread, one
step after the other. The coordinator first inserts the catalog row as
`INITIALIZING`, acquires the recording lease, verifies the selected adapter and
packet registry and resolves the platform scope.

The coordinator next constructs the session and registers its capture sink,
which rejects packets until the session is activated. Then the observers open
and the writer starts. The writer's first act is the [first
checkpoint](#checkpoints), which establishes the state from which playback and
later seeks reconstruct the world. With it the recording begins, at replay time
zero: the writer moves the catalog to `RECORDING` with the time of that point,
the status event is published and `start(...)` completes. The packets captured
meanwhile wait in the session's queue, and nothing can finalize the recording
before. When the catalog cannot be written, the start fails. The periodic
checkpoint scheduler takes over from there.

Capture callbacks enter the central router on Netty's event loop. The router
uses the immutable sink snapshot to evaluate each session's resolved scope and
capture policy, then enqueues only matching packets. It does not perform
format writes, database work, or storage I/O on the capture callback. Each
session queue atomically reserves the payload bytes and a fixed overhead per
packet before accepting an entry; if
the requested reservation exceeds its configured limit, the runtime fails that
recording with `QUEUE_OVERFLOW` rather than blocking the network thread or
discarding an apparently accepted frame.

The scene does not depend on which players are connected. Chunks, blocks and
every entity, including the recorded players themselves, arrive through the
recording's eyes, which the server serves like neutral players. Eyes of the
same recording are merged by object identity and reference counts, so an
entity seen by three eyes is recorded once. What the server sends to listed
players only, such as sounds and particles, is taken where the server sends
it; only public chat comes from player connections. [Virtual observers](virtual-observer.md) and the
[capture source policy](capture-source-policy.md) describe both paths.

A single virtual writer thread owns the session's artifact state. It drains the
queue in order, routes every frame to its [track](recording-tracks.md) and rotates
each track's segments when structural limits are reached. A track's index
records one anchor per checkpoint barrier and the time window of each
segment, not one entry per frame. The checkpoint scheduler requests regular snapshots from the adapter.
Checkpoint frames and normal packet frames remain separate artifact inputs so
the playback engine can reset to a stable snapshot and then apply only the
required delta range.

### Checkpoints

A checkpoint is the state a seek starts from: the scene, the state of every
subject and the contents of the recorded blocks, per [track](recording-tracks.md).
Reading a large scope takes time on the server thread, so a checkpoint is
taken over a window of ticks and not in one:

1. At the **opening point** the adapter detaches what cannot be spread: the
   entities, the subjects, the values that belong to a world and the players
   who are online.
2. The chunks follow over the next ticks, as many per tick as
   `recording.checkpointTickBudget` lets through. The budget is shared by all
   recordings of the server, which are served in the order they asked; two
   recordings take twice as long, not twice as much of a tick.
3. At the **closing point** the last chunk has been read. This is where the
   barrier lies and the checkpoint's time.

While the window is open the packets the recording captures wait in the
session queue, which counts them against `maxQueueBytes`; a window longer than
the queue holds ends the recording with `QUEUE_OVERFLOW`. Once the window
closes, the writer writes them to the stream, and every frame of the window is
also folded into the checkpoint, after the state it was read over. A chunk
that did not change since the last complete checkpoint is not stored again
([parts and bases](recording-tracks.md#parts-and-bases)). A checkpoint therefore describes its closing point, as if it
had been read in an instant: a block that changed after its chunk was read is
in the checkpoint through its own frame, and an entity that moved after the
opening point has its movement applied. A chunk that unloads in the window is
left out; the stream tells playback that it went.

Both points are allocated on the server thread through the same serialized
tick and sequence ordering that publishes captured packets, so every packet
ordered up to the closing point is in the queue once the point is known. The
writer writes the packets up to the opening point to the stream, then those up
to the closing point to the stream and the checkpoint, and leaves only later
packets as deltas after the barrier. Snapshot scheduling latency cannot
backdate world state or let a relative delta straddle both sides of a
checkpoint.

The first checkpoint is taken the same way when the recording starts, once
its watch is open. The writer waits for the watch to finish its first server
tick before it builds the first barrier request, so the first checkpoint
already plans the subjects the watch keeps and their presence begins at replay
time zero. Its window is not part of the recording: the frames of
the window are folded into the checkpoint and not written to the stream, and
the recording starts, at replay time zero, where the window closes.
`start()` completes then, so a recording that is
returned is seekable from its first frame. A first checkpoint that fails, or
that the server cannot take, fails the start.

A scope with `PRELOAD_SCOPE` holds the chunks of its regions loaded for the
window and loads, and **generates**, those that are missing; a world that has
never been visited is generated by recording it. Without regions, or with
`LOADED_ONLY`, a checkpoint contains the chunks that are loaded when it
opens.

The manifest stores the shared barrier timeline: one time and ordinal per
barrier for every track. Each track's index anchor records the ordinal of its
segment and the exact uncompressed segment-body offset at the state boundary.
Segment decoding keeps
the start offset of every frame so playback can resume at that byte boundary,
including when the first required delta has the same replay timestamp as the
checkpoint. The offset is therefore part of seek correctness rather than only
an optimization hint. A track without content at the barrier gets the
anchor but no checkpoint file, so a recording with many tracks does not write
a file per track and barrier.

Finalization stops new capture admission, unregisters the sink, and lets the
writer drain every packet already reserved by a racing producer. The finalizer
then seals the workspace (the `index.bin` of every track, `tracks.json` and the
commit marker `sealed.json`) and publishes from the seal: it transitions the
catalog to `FINALIZING`, validates the segment and checkpoint lists of every
track, creates the manifest, uploads the sealed artifacts from the workspace
with at most four uploads in flight, publishes them, writes the markers, and
commits the `AVAILABLE` transition together with the SHA-256 digest of the
manifest. Playback and reports open a replay only when the stored manifest has
that digest. A storage or database failure repeats the publication with a
growing delay until `recording.publishRetryWindow` ends; an upload that already
published its manifest is not uploaded again. It uses one finalization stage
per replay, so repeated `stop()` calls and a restart cannot produce competing
publication attempts.

A capture checkpoint needs the server thread. A recording that has been told to
stop does not wait for one that is still pending after two seconds: it seals
without that barrier, so a server that shuts down cannot stall the recording.
A checkpoint that takes longer than two minutes fails the recording.

## Workspaces and recovery

Each recording writes its transient files below
`<recording.workspaceRoot>/recordings/<replayId>`: segments, checkpoints, the
local index and the optional diagnostics file. The workspace is not part of the
published replay; playback reads the store.

- When a recording ends, the finalizer seals its workspace: it writes the
  index of every track and `tracks.json`, then `sealed.json` as the commit
  marker, which also holds the reason, the counters and the markers. Every
  publication reads only the seal, so the first attempt, a retry and the
  continuation after a restart are the same path.
- When a recording reaches `AVAILABLE`, the finalizer deletes its workspace.
- A `FAILED` recording keeps its workspace for `recording.keepFailedWork`
  (default seven days) so an operator can inspect the sealed segments and
  checkpoints. The maintenance pass deletes it afterwards.
- The workspace of a deleted replay goes with everything else that is kept of
  it. One the catalog does not know is removed after an hour, unless it is
  sealed: then it is a complete recording that exists nowhere else, for example
  because the server was started with another database. It stays, and the log
  names its folder. Start the server with the right database to publish it, or
  delete the folder.
- Directories outside the configured staging root, symbolic links and the
  staging root itself are never deleted.

The runtime runs a recovery pass during startup, after Flyway and before the
framework service is published. First it continues the publication of every
workspace that has a seal and whose catalog row is `RECORDING` or `FINALIZING`.
Then it marks recordings whose lease expired during a crash as `FAILED` with
`SERVER_CRASH`, releases the leases and logs the affected replay IDs. A
recording that is sealed in a workspace of this server is never failed this
way, and a `FINALIZING` recording of another server is skipped until its lease
has been expired for longer than `recording.publishRetryWindow`. A periodic
pass repeats both steps every half lease TTL: after a fast restart the lease of
the previous process is still held, and a later pass continues the publication
once it has expired. A failed pass is logged; the next one retries it, and the
runtime still starts.

The publisher's own work directory (`artifact-publisher/.publish-*`) is deleted
after a successful or failed publication. Work directories left by a hard kill
are removed at the next startup when they are older than one hour.

### Salvage limitation

A crash after the workspace was sealed loses nothing: the next start publishes
it. A crash before that can leave sealed segments and checkpoints in the
workspace, but the index is written only when the recording is sealed. v1 marks
such a recording `FAILED`
and never promotes a partial recording to `AVAILABLE`; it does not repair the
files into a playable replay. A repair tool that reconstructs the index and
validates the artifacts is post-v1. The failed workspace remains available for
that inspection until its retention expires. The known-limitations page will
repeat this boundary for operators.

## Observe lifecycle events

Subscribe to `framework.events()` when the integration needs status updates for
a UI or command feedback:

```java
ReplayEventPublisher.Subscription subscription = framework.events().subscribe(plugin, event -> {
    if (event instanceof ReplayEventPublisher.RecordingCompleted completed) {
        // Dispatch to the Paper thread before updating Bukkit UI.
    }
});
```

Events are transient notifications, not a durable journal, and listener
failures are isolated from framework operations. Close the subscription when
your plugin is disabled.
