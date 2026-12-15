# Recording

The public recording API creates an isolated replay session. A request defines
what should be captured; the runtime resolves Paper worlds and chunks, opens
the recording's [virtual observers](virtual-observer.md), writes raw packet
frames and checkpoints into [tracks](recording-tracks.md), and publishes a
replay only after finalization succeeds.

```java
RecordingRequest request = RecordingRequest.builder()
        .title("Tournament final")
        .description("Round three, north arena")
        .scope(scope)
        .capturePolicy(policy)
        .budget(framework.defaults().recordingBudget())
        .options(framework.defaults().recordingOptions())
        .participants(Set.of(player.getUniqueId()))
        .build();

framework.recordings().start(request).thenAccept(session -> {
    // Store session.id() or session.replayId(); do not block this callback.
});
```

`RecordingService.start(...)` returns a `CompletionStage<RecordingSession>`.
The session is available only after the runtime has created the catalog entry,
resolved the capture scope, installed its sink, and reached `RECORDING`.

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
- `PRELOAD_SCOPE` requires at least one region. It makes every checkpoint load
  the chunks it covers before the snapshot; `LOADED_ONLY` checkpoints contain
  only chunks that are already loaded.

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
would be incomplete. In a region-only scope the fixed eyes decide the area, and
participants serve application-level purposes such as highlighted players or
catalog presentation.

## Configure the observers

`RecordingOptions.observers(...)` sets how the eyes behave: how long a
companion stays after its player logged out, the largest view distance of a
fixed eye, budgets for eyes and companions, and how often entity inventories
are read. All budgets are unlimited by default.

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

## Configure packet capture

`CapturePolicy` controls public, per-recording choices. Independently of the
policy, every packet definition declares one capture disposition:

- `SCENE` packets enter the scene,
- `RECIPIENT_STATE` packets enter the receiving player's state track,
- `CONFIGURABLE` packets are captured only when the policy allows them,
- `DISCARD` packets are connection-control, unsupported or viewer-local data
  and never become recording data.

The adapter therefore rejects connection-control, unsupported, viewer-local
and non-recipient-state packets before a recording sees them, regardless of
the policy.

A packet sent only to players is not automatically public scene data. Every
definition recorded from player connections also declares a
`PacketDelivery` audience and identity. The shared delivery aggregator waits
for the one-tick ordering window (and is flushed before every checkpoint
barrier), gives the server-sends hook its chance to confirm effects, keeps a
confirmed hook event authoritative for later copies still queued on a busy
connection, and attaches delivery facts to each packet. Each recording then resolves its
scope and policy before a `DeliveryMatcher` merges scene copies. Publicity and
privacy are therefore decided per recording, and copies outside a recording's
scope never hide copies inside it. The full audience rules are in
[capture source policy](capture-source-policy.md#packet-delivery).

`RECIPIENT_STATE` packets have no position of their own. In a region scope,
capture filters them by the recipient's latest player anchor, sampled by Argus
each server tick. The anchor is at most one tick old; a recipient outside the
scope is not recorded.

```java
CapturePolicy policy = CapturePolicy.builder()
        .includeChat(true)
        .chatFilter(text -> !text.isBlank())
        .chatVisibility(chat -> chat.allOnlineRecipients()
                || chat.intrinsicVanillaBroadcast())
        .privateEffects(CapturePolicy.PrivateEffectRoute.STATE)
        .privateChat(CapturePolicy.PrivateChatRoute.STATE)
        .includePublicAnnouncements(false)
        .allowCustomPayload(Key.key("my_plugin:replay_marker"))
        .excludePacketCategory(CapturePolicy.PacketCategory.CONFIGURABLE)
        .build();
```

Available packet categories are `STATEFUL`, `EPHEMERAL`, and `CONFIGURABLE`.
Chat is included by default and may be filtered with `chatFilter(...)`. The
predicate is called on normalized chat text, so it must be non-blocking and
must not perform database, network, or Bukkit operations. `includeChat` and
`chatFilter` apply first; then `chatVisibility(Predicate<ChatContext>)` decides
whether a message is public scene content. The default visibility rule makes
a message public only when it is not an explicitly private vanilla type and
either an intrinsically public vanilla broadcast (death, join, quit or
advancement) or delivered to every online player. Channel chat delivered to a
subset is therefore private by default even with the standard chat type, and
vanilla whisper/team types and action-bar overlays are never public. The
predicate receives safe `ChatContext` facts (`ChatKind`, sender, text, chat
type key, recipients, online count, coverage flags); it runs on the capture
thread and must obey the same non-blocking rules as `chatFilter`.

Private chat is never scene data. `privateChat(...)` selects `STATE` (the
default) to keep it in the recipient's subject state track or `DROP` to ignore
it. Private effects use `privateEffects(...)`: `DROP`, `STATE` (default), or
the explicit `SCENE` opt-in that promotes each eligible private copy to scene
data. With `STATE`, a private copy is kept only for recording participants;
when the request has no explicit participants, every in-scope player counts as
a participant. Private state uses the recipient subject and latest anchor,
while `SCENE` keeps each promoted copy's own position and identity and may
therefore record several frames for effects such as per-player sounds with
different random seeds.

Titles and action bars are `CONFIGURABLE` and safe to replay, not viewer-local
discard data. `includePublicAnnouncements(...)` is off by default. When
enabled, a title or action bar is recorded once only if every online player
received it; partial deliveries are dropped. Custom payload capture is closed
by default; explicitly allow every accepted channel.

## Set budgets and checkpoints

`ReplayBudget` separates required structural limits from optional session
limits. `maxSegmentBytes` is mandatory and rotates the uncompressed packet
stream into manageable segments. Optional limits include segment duration,
total duration, total bytes, packets, segments, queue bytes, and pending upload
bytes.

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
point-in-time metrics and one lifecycle operation: `stop()`.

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

## Mark points in time

A marker is a point on the timeline of a replay, such as a kill, a round
start or a goal. It carries data of a kind you define, the way a metadata key
carries a value.

```java
record Kill(UUID killer, UUID victim, String weapon) {}

MarkerKey<Kill> KILL = MarkerKey.of(Key.key("my_plugin", "kill"), Kill.class);
ReplayMarkers.register(KILL);   // once, so that the editor can show its fields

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
- `mark(...)` returns `false` when the recording is not running, when the
  replay already has 1,024 markers or when the data is longer than 4,096
  characters as JSON.
- Markers are kept in memory and written as one metadata revision when the
  recording ends, as the value `replay:markers` (`ReplayMarkers.KEY`). A
  recording that fails or is cut short by a crash loses them. If writing fails,
  the recording still becomes `AVAILABLE` and the failure is logged.
- A marker of a kind nobody has registered, for instance because its plugin
  was removed, stays in the replay and appears in the editor as plain fields.

Read them back with `metadata.value(ReplayMarkers.KEY)` and
`marker.data(KILL)`. They can be edited like any metadata, with the usual
revision checks.

## Lifecycle and integrity

The recording state machine is owned by the runtime:

```mermaid
flowchart LR
    initializing["INITIALIZING"] -->|"catalog, lease, scope, initial checkpoint,<br/>sink registration, and activation succeed"| recording["RECORDING"]
    initializing -->|"initialization or shutdown failure"| failed["FAILED"]

    recording -->|"manual stop, clean budget limit,<br/>or normal server shutdown"| finalizing["FINALIZING"]
    recording -->|"queue overflow, adapter/sink failure,<br/>or unrecoverable runtime error"| failed

    finalizing -->|"queue drained, artifacts validated,<br/>published, and catalog committed"| available["AVAILABLE"]
    finalizing -->|"corruption, storage, database,<br/>or finalizer failure"| failed

    available -->|"delete requested"| deleting["DELETING"]
    failed -->|"delete requested"| deleting
```

- `INITIALIZING`: catalog creation, scope resolution, and capture preparation.
- `RECORDING`: the session accepts captured packets.
- `FINALIZING`: capture has stopped; queues are drained, indexes and manifests
  are produced, artifact integrity is verified, and the artifact is published.
- `AVAILABLE`: artifact and catalog are ready for playback.
- `FAILED`: the replay is not playable. Inspect `failureCode()` and the safe
  diagnostic description. It can be deleted and keeps its failure while it is
  `DELETING`.
- `DELETING`: the catalog entry and artifact are being removed.

Queue overflow, adapter failure, storage failure, database failure, corruption,
an incompatible adapter, an internal failure, or an interrupted server may
produce `FAILED`. The runtime does not publish a partial replay as available.
During normal server shutdown it first attempts clean finalization; a shutdown
timeout forces remaining recordings to fail instead of advertising uncertain
artifacts.

## Internal recording pipeline

`start(...)` is an asynchronous activation sequence rather than a direct
capture toggle. The coordinator first inserts the catalog row as
`INITIALIZING`, acquires the recording lease, verifies the selected adapter and
packet registry, resolves the platform scope, and asks the adapter to encode an
initial checkpoint at replay time zero. The initial checkpoint establishes the
state from which playback and later seeks can reconstruct the world.

The coordinator next constructs the session and registers its capture sink
*before* persisting the `RECORDING` transition. While the session remains
`INITIALIZING`, its sink rejects packets. This ordering closes the gap between
the catalog transition and capture registration without accepting packets that
the catalog does not yet describe as recorded. Once the transition succeeds,
the session activates its writer and periodic checkpoint scheduler.

Capture callbacks enter the central router on Netty's event loop. The router
uses the immutable sink snapshot to evaluate each session's resolved scope and
capture policy, then enqueues only matching packets. It does not perform
format writes, database work, or storage I/O on the capture callback. Each
session queue atomically reserves payload bytes before accepting an entry; if
the requested reservation exceeds its configured limit, the runtime fails that
recording with `QUEUE_OVERFLOW` rather than blocking the network thread or
discarding an apparently accepted frame.

The scene does not depend on which players are connected. Chunks, blocks and
every entity, including the recorded players themselves, arrive through the
recording's eyes, which the server serves like neutral players. Eyes of the
same recording are merged by object identity and reference counts, so an
entity seen by three eyes is recorded once. Packets that only real players
receive, such as sounds, chat and titles, come from their connections. The
shared delivery aggregator holds their copies through the one-tick ordering
window, accepts the server-sends hook as authority for broadcast effects (and
keeps that confirmation for copies still queued on busy connections), and
flushes pending events before a checkpoint barrier. Each recording then
applies its scope, participants and `CapturePolicy`, and its delivery matcher
merges accepted scene copies. [Virtual observers](virtual-observer.md) and the
[capture source policy](capture-source-policy.md) describe both paths.

A single virtual writer thread owns the session's artifact state. It drains the
queue in order, routes every frame to its [track](recording-tracks.md), rotates
each track's segments when structural limits are reached, and records seek
points. The checkpoint scheduler requests regular snapshots from the adapter.
Checkpoint frames and normal packet frames remain separate artifact inputs so
the playback engine can reset to a stable snapshot and then apply only the
required delta range.

Periodic checkpoints use an adapter capture barrier rather than
the earlier scheduler trigger as their artifact timestamp. Paper allocates that
barrier on the main thread after any requested chunk preloading and through the
same serialized tick/sequence allocator that publishes captured packets. The
writer then drains every packet ordered at or before the barrier, writes the
checkpoint with its actual monotonic time and Paper tick, and leaves only later
packets as post-checkpoint deltas. Snapshot scheduling latency therefore cannot
backdate world state or cause the same relative delta to straddle both sides of
the checkpoint.

Each checkpoint seek point records the ordinal of its segment and the exact
uncompressed segment-body offset at the state boundary. Segment decoding keeps
the start offset of every frame so playback can resume at that byte boundary,
including when the first required delta has the same replay timestamp as the
checkpoint. The offset is therefore part of seek correctness rather than only
an optimization hint.

Finalization stops new capture admission, unregisters the sink, and lets the
writer drain every packet already reserved by a racing producer. The finalizer
then transitions the catalog to `FINALIZING`, validates the sealed segment and
checkpoint lists of every track, writes each track's `index.bin`, enforces any pending-upload budget,
creates the manifest, publishes the artifacts, and commits the `AVAILABLE`
transition. It uses one finalization stage per session, so repeated `stop()`
calls cannot produce competing publication attempts.

## Workspaces and recovery

Each recording writes its transient files below
`<recording.workspaceRoot>/recordings/<replayId>`: segments, checkpoints, the
local index and the optional diagnostics file. The workspace is not part of the
published replay; playback reads the storage backend.

- When a recording reaches `AVAILABLE`, the finalizer deletes its workspace.
- A `FAILED` recording keeps its workspace for `recording.keepFailedWork`
  (default seven days) so an operator can inspect the sealed segments and
  checkpoints. The maintenance pass deletes it afterwards.
- A workspace without a catalog row is an orphan. It is removed after one hour;
  a workspace of a replay in `DELETING` is removed immediately.
- Directories outside the configured staging root, symbolic links and the
  staging root itself are never deleted.

The runtime runs a recovery pass during startup, after Flyway and before the
framework service is published. It marks recordings whose lease expired during
a crash as `FAILED` with `SERVER_CRASH`, releases the leases and logs the
affected replay IDs. A periodic pass repeats the recovery every half lease TTL,
so a fast restart cannot miss an expired lease. A failed recovery pass is
logged; the periodic pass retries it, and the runtime still starts.

The publisher's own work directory (`artifact-publisher/.publish-*`) is deleted
after a successful or failed publication. Work directories left by a hard kill
are removed at the next startup when they are older than one hour.

### Salvage limitation

A crash can leave sealed segments and checkpoints in the workspace, but the
index is written only during finalization. v1 marks such a recording `FAILED`
and never promotes a partial recording to `AVAILABLE`; it does not repair the
files into a playable replay. A repair tool that reconstructs the index and
validates the artifacts is post-v1. The failed workspace remains available for
that inspection until its retention expires. The known-limitations page will
repeat this boundary for operators.

## Observe lifecycle events

Subscribe to `framework.events()` when the integration needs status updates for
a UI or command feedback:

```java
ReplayEventPublisher.Subscription subscription = framework.events().subscribe(event -> {
    if (event instanceof ReplayEventPublisher.RecordingCompleted completed) {
        // Dispatch to the Paper thread before updating Bukkit UI.
    }
});
```

Events are transient notifications, not a durable journal, and listener
failures are isolated from framework operations. Close the subscription when
your plugin is disabled.
