# Playback

Playback opens a replay for one Paper player. Every `PlaybackSession` owns an
independent position, play intent, speed, buffer window, and lifecycle. Two
viewers can watch the same replay without affecting one another.

The framework replays raw, adapter-bound packets. It owns the playback bridge,
timeline, buffering, checkpoint reconstruction, and safe initial observer
placement; your plugin owns the remaining viewer experience around it,
including permissions, game mode, inventory, hotbar, resource pack, and
restoration of normal player state.

## Open a viewer session

Only an `AVAILABLE` replay can be opened. Supply the online Paper player; the
buffer options start from the runtime's defaults:

```java
PlaybackRequest request = PlaybackRequest.builder(framework.defaults())
        .replay(replayId)
        .viewer(player)
        .observerPlacement(ObserverPlacement.automatic(replayWorld))
        .build();

framework.playbacks().open(request).thenAccept(session -> {
    session.play();
});
```

`PlaybackService.open(...)` validates the replay and viewer boundary, places
the observer, prepares the viewer bridge, and returns a
`CompletionStage<PlaybackSession>`.
Handle failure asynchronously. The `Player` reference is used only at this
Paper-facing boundary; `PlaybackSession.viewerId()` provides the stable viewer
UUID thereafter.

An integration should arrange the viewer environment before opening playback
and undo it when the session reports `PlaybackCompleted`. The framework
deliberately does not clear inventories, reserve worlds, render controls, or
restore the player's pre-replay position; [prepare the
viewer](#prepare-the-viewer) explains how an integration does it. Replay
Studio (`replay-studio`) is the complete example.

## Place the observer

Observer placement completes before the first checkpoint is applied. The
default, used when no placement is supplied, derives a position from the first
player or entity the replay shows and uses the viewer's current world. Integrations that create a dedicated replay world should select it
explicitly:

```java
.observerPlacement(ObserverPlacement.automatic(replayWorld))
```

The world must fit the dimension the replay starts in. A client applies
chunks with the height of its own dimension, so the playback checks the
world's build limits against the recorded ones before the viewer moves and
fails the open when they differ; nothing of the replay is sent then. A replay
that starts in the nether does not open in an overworld-type world.

An integration that cannot know the start dimension in advance supplies the
world when the playback asks for it. The playback names the recorded world it
shows first, with the dimension it was recorded in:

```java
.observerPlacement(ObserverPlacement.automatic(recorded -> {
    // recorded.key(), recorded.dimensionType(), recorded.minY(), recorded.height()
    return CompletableFuture.completedFuture(viewerWorldFor(recorded));
}))
```

Automatic placement prefers a replayed player, falls back to another replayed
entity, and tests candidate positions around that anchor. It takes the first
moment of the replay that shows either: a recording that follows players shows
no world before one of them is there. It fails the open operation when the
whole replay has no usable anchor. This is preferable to placing the observer
at an unrelated spawn location where the replay chunks are not visible.

An integration can instead select an exact position:

```java
.observerPlacement(ObserverPlacement.fixed(
        new Location(replayWorld, 500.5, 92.5, -199.5, 0.0F, 0.0F)))
```

A fixed placement shows the first recorded world whose dimension fits the
location's world and fails when none does.

The runtime rejects unloaded worlds, non-finite or out-of-bounds coordinates,
positions outside the world border, and positions whose feet or head intersect
an unsafe block. It loads the destination chunk asynchronously and uses
Paper's asynchronous teleport API. Do not block the server thread on the
returned playback stage. A rejected or changed teleport fails opening rather
than applying replay packets from the wrong location.

## Prepare the viewer

The viewer is a real player on your server. During playback the client shows
the recorded scene, but the server still sees the player where they stand,
with their own inventory, health and game mode. What the framework does and
what is left to the integration:

| Framework | Integration |
|---|---|
| sends the recorded scene to the viewer only, on the viewer's own timeline | chooses where the viewer stands: their current world or a world of its own |
| filters recorded packets that would change the viewer's own state (health, abilities, game mode, inventory) | changes the player for the playback (inventory, game mode, flying) and restores them afterwards |
| closes the playback when the viewer leaves the server or the framework is disabled | decides what happens to the player then |
| reports every end once through `PlaybackCompleted` | restores the player when that event arrives |

### Order of a playback

1. **Save** the player's state before changing anything (see the table
   below).
2. **Choose** the world the replay is shown in. A world of its own per
   dimension keeps other players, mobs and block changes out of the scene;
   [worlds and recorded players](#worlds-and-recorded-players) explains why
   the dimension must match. The playback places the viewer there when it
   opens.
3. **Prepare** the player: clear the inventory, set the game mode, allow
   flight, add your controls.
4. **Open** the playback with an `ObserverPlacement` for that world. If `open`
   fails, restore the player right away: no session exists and no
   `PlaybackCompleted` follows.
5. **Restore** the player when `PlaybackCompleted` arrives for the session,
   whatever closed it.

Keeping step 5 in the event listener, and not after your own `close()`
call, gives every way a playback can end one path back.

### What to save

A player's state that a playback environment typically changes:

| Area | Bukkit |
|---|---|
| location, including the world | `getLocation()`, `teleportAsync(...)` |
| game mode | `getGameMode()` |
| inventory, armor, off hand, selected slot, cursor | `getInventory()`, `getItemOnCursor()` |
| health, absorption, food, saturation, exhaustion, air | `getHealth()`, `getAbsorptionAmount()`, `getFoodLevel()`, … |
| experience: level, progress, total | `getLevel()`, `getExp()`, `getTotalExperience()` |
| movement: allow flight, flying, fly and walk speed, gravity, fall distance | `getAllowFlight()`, `isFlying()`, `getFlySpeed()`, … |
| flags: invulnerable, invisible, glowing, collidable | `isInvulnerable()`, … |
| fire and freeze ticks, potion effects | `getFireTicks()`, `getActivePotionEffects()` |

Save only what your environment changes. Write the saved state to disk
before the first change: after a crash the player joins again in their
playback state, and only a file lets your plugin restore them on that join.

### Where to restore

`PlaybackCompleted.reason()` says how the session ended and on which thread
the listener runs ([why a session ended](#why-a-session-ended)):

| Reason | Thread | Restore |
|---|---|---|
| `CLOSED`, `FAILED` | any | schedule a task on the server thread; the player is online |
| `VIEWER_DISCONNECTED` | server thread, inside the quit event | restore synchronously, right in the listener: Paper saves the player after the quit event, so a scheduled task comes too late |
| `RUNTIME_SHUTDOWN` | server thread, in the framework's `onDisable` | restore synchronously; no task runs after disabling |

```java
framework.events().subscribe(plugin, event -> {
    if (!(event instanceof ReplayEventPublisher.PlaybackCompleted completed)) {
        return;
    }
    if (completed.reason().deliveredSynchronously()) {
        restoreNow(completed.viewerId());         // server thread, same tick
    } else {
        Bukkit.getScheduler().runTask(plugin, () -> restoreNow(completed.viewerId()));
    }
});
```

`restoreNow` must not block and must not wait for anything asynchronous:
teleport with `teleport(...)`, not `teleportAsync(...)`, when the player is
leaving. If the player's original world is gone, fall back to a spawn.

Your own plugin is disabled before the framework, so it never sees
`RUNTIME_SHUTDOWN` for its own sessions. In `onDisable`, close the event
subscription first (a scheduled task would fail in a disabled plugin), then
close its sessions and restore its viewers synchronously, then delete the
saved state.

Replay Studio follows this order, with one viewer world per dimension and a
snapshot file per viewer in `plugins/ReplayStudio/viewer-snapshots/`
(`replay-studio`, package `viewer`). Each area of the player, such as the
inventory or the vitals, is a `SnapshotFacet<T>`: it captures a record and
restores from it, and the record's [codec](../replay-document/README.md#records) defines the
area's shape in the file. A file of a newer `format` than Studio knows is never
read.

## Internal playback pipeline

Opening a replay first reserves the viewer UUID in the runtime coordinator.
This prevents two asynchronous opens from creating competing sessions for the
same player. The runtime then validates the catalog entry, verified artifact
manifest, and adapter compatibility, creates the Paper playback bridge, and
registers the session only when the reservation remains valid. A terminal
session releases both its session ID and viewer reservation.

The session owns a `PlaybackTimeline` that serializes control operations and a
separate virtual packet scheduler for frame emission. The timeline retains the
user's play intent separately from its current status: an intended playback can
become `BUFFERING` while storage work is pending, then resume automatically
only after the buffer reports that `minimumResumeBuffer` is available. A manual
pause clears the play intent, so a completed prefetch does not unexpectedly
resume a viewer who paused.

The timeline plays two [tracks](recording-tracks.md): the global track and the
track of the viewed world. Each has its own buffer, and the timeline merges
their frames by elapsed time, server tick and sequence. The least buffered of
the two decides when playback may resume. Seeking scans the shared
`BarrierTimeline` from the manifest, and each played track resolves its own
anchor for that barrier ordinal.

The prefetch planner selects immutable segments around the current position.
For forward playback it retains the configured history and preloads ahead; for
seeking it prioritizes the target range. The forward window is scaled by the
selected speed and every plan is constrained by the session-local disk budget.
The shared disk cache verifies segment digests on both cache hits and fetches,
coalesces concurrent fetches of the same digest, and gives sessions leases so
active segments cannot be evicted.

Decoded frames enter a session-local buffer. The virtual scheduler orders them
by elapsed time, server tick, and sequence, emits only frames beyond the
viewer's shown position, and sends them through the Paper viewer bridge. A buffer miss pauses
the virtual clock rather than advancing the timeline without packets. The
bridge applies the version-specific rewrite and outbound gating required to
keep replay packets confined to the intended viewer.

The viewer's connection paces the bridge. Its outbound queue writes only while
the connection is writable, so what the viewer has not received yet waits in
the queue, where a seek can still discard it, and not in the connection's
write buffer. When the oldest queued packet waited longer than
`maximumOutboundDelay`, the scheduler pauses the clock as for a buffer miss
and resumes once the queue is empty and the data is there. The status is
`BUFFERING` in both cases; the stall monitor tells them apart.

Decoded segments are atomic memory-residency units. If any frame from a segment
is registered as loaded, the complete segment remains available until the
retention window or memory budget evicts that segment as a whole. This prevents
prefetch retention from creating silent gaps inside a loaded segment.

The memory budget belongs to the whole session; the buffers of all its tracks
share it, so a dense world track can use what quiet tracks leave free. A frame
is accounted with its payload plus 96 bytes for the objects that hold it, so a
dense segment of a million frames takes about 100 MiB. Eviction drops the
segments farthest from the position first, but never the segment at the
position (up to the minimum resume buffer ahead) or one a query waits for. A
prefetched segment that does not fit is dropped instead of pushing those out,
and loaded again once memory is freed; pinned segments may exceed the budget
rather than break playback. The budget must be large enough for at least one
decoded recording segment; an undersized budget fails explicitly instead of
retaining a partial segment.

Chat reaches the viewer as the public saw it. Public player chat is replayed
as unsigned disguised chat with its original decoration, because signatures
and message indexes belong to the recorded connection. Whispers and team
messages are never recorded, and of the system messages only those every
online player received are, such as death, join, quit and advancement
messages; see the
[capture source policy](capture-source-policy.md). The action bar, titles
and other HUD state of recorded players stay out of the viewer's client.

A replay shows the recorded sidebar, the objectives of the player list and
below the names, and the teams. While it
plays, the viewer's live teams and objectives are taken away from its client
and live scoreboard packets are held back; replay teams and objectives carry
names of their own session, so a live team with the same name is never
touched. When the playback ends, however it ends, the viewer gets its live
scoreboard in full again. Nothing has to be saved or restored for it.

## Control the timeline

```java
session.play();
session.pause();
session.speed(PlaybackSpeed.DOUBLE);

session.seekBy(Duration.ofSeconds(-10));
session.seekTo(Duration.ofMinutes(2));
session.restart();
session.close();
```

- `play()`, `pause()`, and `speed(...)` are non-blocking and thread-safe.
- `restart()`, `seekTo(...)`, `seekBy(...)`, and `close()` return a completion
  stage with the resulting `PlaybackSnapshot`.
- Absolute and relative seeks are clamped to the range from zero through the
  replay duration.
- `restart()` preserves the current play intent.
- Repeated `close()` calls are idempotent.
- `close()` removes what the replay added to the viewer's client and what
  would survive a world change: boss bars, tab-list entries, entities and
  block cracks, all of which carry replay-owned identities. A session that
  fails removes the same things before its completion is reported.
- The viewer's ticking is set to the live server's again.
- Chunks, weather and the world border are not restored: the integration
  moves the viewer to another world, and the client takes all three from the
  world it enters. The viewer's live state, such as live boss bars, is the
  integration's concern.

Supported speeds are `QUARTER` (0.25x), `HALF` (0.5x), `NORMAL` (1x),
`DOUBLE` (2x), and `QUADRUPLE` (4x). Pause is an explicit state, not a
zero-speed setting.

### Pause and speed

The viewer's client simulates the world itself: projectiles fly, items fall,
rain falls and the clocks count on, whether or not frames arrive. The playback
owns that simulation for the whole session, so the viewer's client never
follows the live server's `/tick` state. The viewer is a neutral observer: the
playback never slows or freezes the viewer's own movement. At every change of
status or speed the playback sets the client's ticking:

| Playback | Client ticking |
| --- | --- |
| `PLAYING` at 0.25x, 0.5x or 1x | running at the normal rate of 20 ticks per second |
| `PLAYING` at 2x or 4x | running at 20 ticks per second times the speed: 40 or 80 |
| `PREPARING`, `BUFFERING`, `PAUSED`, `ENDED` | frozen |
| recording had `/tick freeze` | frozen, also while playing |

A frozen client stops what it simulates: entities that are not players,
projectiles, falling blocks, particles, weather and the clocks. A pause
therefore shows the picture of the pause position, and resuming does not
jump. Players, and so the viewer, are exempt from the freeze and move
normally. The recording stores whether the server froze its ticking and its
rate; only the freeze is applied. `/tick step` and `/tick sprint` are not
recorded.

Limits of the client:

- A client cannot run slower than its normal rate without slowing the viewer
  too, so below normal speed it keeps its normal rate. What the recording
  moves, such as players and animals, is slowed by the packets and stays
  smooth. What the client simulates itself, such as arrows in flight, falling
  sand, rain and the clocks, runs at normal speed between those packets, and
  the next packet puts it back.
- Above normal speed the client does not move the viewer faster than at
  normal speed. Animals the recording moves look less smooth at 2x and 4x.

Do not assume overlapping seek requests will all take effect. A newer seek can
supersede an in-flight seek; treat a failed or cancelled seek stage as a normal
control-race outcome and use the latest `snapshot()` for the current state.

Seek to a marker by reading the markers of the replay
([Mark points in time](recording.md#mark-points-in-time)) and passing
`marker.at()` to `seekTo(...)`.

## Worlds and recorded players

A recording can span several worlds, each stored in a
[track](recording-tracks.md) of its own. A session shows one of them at a
time: `scene().world()` names it. It starts as the world of the placement
anchor.

```java
session.scene().players().thenAccept(players -> {
    for (RecordedPlayer player : players) {
        player.location().ifPresent(location -> {
            // location.world(), x, y, z, yaw, pitch
        });
    }
});
```

`players()` of the scene lists every player the replay knows at the scene's
position, sorted by name, in every world. A player who is not part of the
scene right now, for example after logging out, has no location. Players in
the viewed world are known from the frames already played; for every other
world the session reads that world's track up to the current position, which
is why the result is asynchronous.

To follow a player into another world, switch the session and move the viewer
to a world of the new dimension in the same call:

```java
Key recorded = target.location().orElseThrow().world();

session.switchWorld(recorded, world -> {
    // world.dimensionType(), world.minY(), world.height()
    World viewerWorld = viewerWorldFor(world); // your own world per dimension
    return viewer.teleportAsync(new Location(viewerWorld, x, y, z))
            .thenAccept(moved -> { });
}).thenAccept(snapshot -> { /* the scene of the other world is built */ });
```

A client applies chunks with the height of its own dimension, so a nether
scene in an overworld-type world breaks the client's connection. The switch is
therefore one operation. The playback holds back every replay packet, lets
your move bring the viewer into the new world, checks that the viewer's world
fits the recorded one, and only then rebuilds the scene of the new world at
the current position, like a seek. Frames of the old world never reach the
viewer after it moved, and frames of the new world never before. A seek
that starts meanwhile waits until the viewer's world is settled.

If your move fails, the viewer stays where it was, the old scene is built
again and the returned stage fails with your failure. If the viewer is in a
world that does not fit after the move, the session fails: the client cannot
show any scene of the replay in that world. The framework moves the viewer
only through your move; it never teleports by itself after the open.

Replay Studio keeps one viewer world per dimension and offers a players
menu: a left click goes to the player, a right click opens the player's
inventory.

## Entities, state and interactions

`PlaybackSession.scene()` returns what the viewer was shown as one immutable
copy. Its `position()`, `world()`, entities, players and states all belong to
that one position, however the playback moves on; ask `scene()` again for a
newer one. While a seek runs, the scene is the one shown before it; when the
seek completes, `scene()` shows the target position. The scene answers:

| Method of `PlaybackScene` | Returns | I/O |
|---|---|---|
| `entities()` | every entity of the viewed world with type, position, name, health, equipment, effects and flags | none |
| `entity(int)` | the entity a viewer's client knows by this ID | none |
| `state(RecordedSubject)` | the inventory, held slot, vitals and experience of a player, or the inventory of an entity; empty where the recording did not keep the subject | reads the subject's state track |
| `container(Key, BlockPosition)` | the contents of a chest, barrel, furnace or other container block | reads the world's block state track |
| `players()` | every player in every world | reads other world tracks |

A viewer clicking a replay entity produces a `PlaybackEntityInteracted`
event, a click on a recorded container a `PlaybackBlockInteracted` event.
[Recording tracks](recording-tracks.md#api) shows each of these with an
example.

## Interpret snapshots and states

`PlaybackSession.snapshot()` returns an immutable view containing the current
position, total duration, speed, state, and buffered time before and after the
position.

```mermaid
flowchart LR
    preparing["PREPARING"] -->|"prepare() begins"| buffering["BUFFERING"]
    buffering -->|"minimum resume buffer ready<br/>and play intent is true"| playing["PLAYING"]
    buffering -->|"pause or completed seek<br/>without play intent"| paused["PAUSED"]

    playing -->|"pause"| paused
    paused -->|"play"| buffering
    playing -->|"segment range unavailable"| buffering
    playing -->|"timeline reaches duration"| ended["ENDED"]

    preparing -->|"open, seek, bridge, or artifact failure"| failed["FAILED"]
    buffering -->|"open, seek, bridge, or artifact failure"| failed
    playing -->|"open, seek, bridge, or artifact failure"| failed
    paused -->|"open, seek, bridge, or artifact failure"| failed

    preparing -->|"close"| closed["CLOSED"]
    buffering -->|"close"| closed
    playing -->|"close"| closed
    paused -->|"close"| closed
    ended -->|"close"| closed
```

- `PREPARING`: replay metadata and the viewer bridge are being initialized.
- `BUFFERING`: checkpoint or segment data is loading.
- `PLAYING`: the virtual playback clock advances and due frames are emitted.
- `PAUSED`: the timeline is intentionally stopped but may retain or prefetch
  data.
- `ENDED`: the position reached the replay duration. The session stays open:
  the viewer may seek back or restart.
- `CLOSED`: resources were released and the session cannot be used again.
- `FAILED`: the session stopped after an artifact, bridge, or playback error.

Do not equate a full configured prefetch window with immediate playback. The
runtime needs at least `minimumResumeBuffer` before automatic resume after a
buffering transition.

## Seek reconstruction

A replay stores time-ordered packet segments plus periodic checkpoints. To seek
to a target, the runtime finds the closest checkpoint at or before that time,
ensures the relevant data is available, resets the viewer's replay view, emits
the checkpoint, then applies packet deltas through the requested position. This
reconstructs a coherent client-visible state without replaying the entire
recording from its beginning.

Internally, a seek first increments the timeline's operation generation,
suspends scheduled frame emission, and waits for already accepted live output
to become idle. The seek engine clamps the target to the replay duration and
finds the floor checkpoint in the index. A backward seek, a target in another
checkpoint lineage, an invalid scene, or a superseded operation resets the
bridge and applies the complete checkpoint plus its required deltas.

A forward seek can use an incremental path when the current scene is valid and
the current and target positions share the same floor checkpoint. In that case
the runtime retains the loaded chunks and replay entities and applies only
frames after the viewer's shown cursor through the target. This is
the common path for a short forward control such as `+10s`. The conservative
full rebuild remains the fallback whenever those invariants cannot be proven.

Both paths hand their reconstruction data to the bridge in one call; the
viewer's connection paces it. Versioned adapters retain only
packet descriptors marked as checkpoint-relevant during reconstruction, so
historical sounds, particles, animations, chat-style presentation, and other
transient frames are not replayed as a burst. Normal timeline playback still
emits allowed transient packets at their recorded time. Paper bridges process
at most their existing bounded number of outbound operations per event-loop
turn, flush once per turn, and stop while the viewer's connection is not
writable.

The timeline completes a seek only after the bridge reports its replay output
idle: everything was accepted by the connection and
the connection is writable again. A newer seek discards an older operation's
queued output, marks the partially reconstructed scene invalid, and forces the
new operation through a full rebuild. Integrations must therefore handle a
superseded seek stage without treating it as replay corruption.

Checkpoint reconstruction starts at the checkpoint's indexed segment-body
offset, not at its timestamp alone. The offset is an exclusive state boundary:
the checkpoint already represents every earlier frame, while the frame that
starts at the boundary and all later frames remain replay deltas. This matters
when several frames and a checkpoint share the same nanosecond timestamp; their
recording order remains deterministic without applying a frame twice or
silently omitting it.

The viewer's shown position is one value, owned by the bridge: the time up to
which every frame was handed over, and the last frame that was. The scheduler
and the seek engine read it; there is no second cursor. A seek hands its frames
over together with the position it serves up to, and the bridge changes the
scene it shows and that position in one step. An incremental seek that finds
no new frames therefore leaves the cursor unchanged; resetting it to the
checkpoint would replay frames the viewer already received. A full rebuild
that finds no delta frames moves the cursor past every frame at the checkpoint
timestamp, because the checkpoint body already represents them. A full rebuild
builds its new scene aside, so `PlaybackSession.scene()` keeps answering with
the old scene and its position until the rebuilt one replaces it. The playback
clock is one immutable state behind a volatile reference; a scheduler pass
reads it once and decides everything on that one state.
The path-independence tests compare the
client state of linear playback, direct and backward seeks, random seek
sequences and a restart at the same replay time.

This is why regular recording checkpoints and compatible adapter/protocol data
are essential. A damaged artifact, a missing floor checkpoint, or an
incompatible adapter prevents reliable playback and results in failure rather
than a best-effort partial view.

A checkpoint reconstructs the tab list from all online player profiles at its
barrier and the boss bars of the viewed world's scene. The bridge drops
boss-bar updates and removals for IDs the viewer does not know. Block destruction progress is a transient visual: a seek
removes existing cracks and does not restore their progress at the barrier.

## Tune buffering per session

`PlaybackBufferOptions` controls session-local resources:

```java
PlaybackBufferOptions buffer = PlaybackBufferOptions.builder()
        .preloadAhead(Duration.ofSeconds(45))
        .retainBehind(Duration.ofSeconds(20))
        .minimumResumeBuffer(Duration.ofSeconds(3))
        .maximumOutboundDelay(Duration.ofSeconds(1))
        .memoryBudgetBytes(512L * 1024 * 1024)
        .diskBudgetBytes(2L * 1024 * 1024 * 1024)
        .maxParallelFetches(4)
        .build();
```

All durations, byte budgets, and the fetch limit must be positive. Start with
the runtime defaults unless a particular audience or storage backend justifies
different resource use. Larger prefetch windows can improve remote-storage
playback but increase cache and memory pressure; use per-session budgets to
keep concurrent viewers predictable.

## Observe and clean up

`ReplayEventPublisher` emits:

| Event | When |
|---|---|
| `PlaybackOpened` | once per session, when `open` completes; the session is paused at the start |
| `PlaybackStatusChanged`, `PlaybackSpeedChanged`, `PlaybackSeeked`, `PlaybackBufferChanged` | while the session runs |
| `PlaybackDiagnostic` | a session stalls for data or for the viewer's connection, or loads slowly |
| `PlaybackCompleted` | once per session, when it ended, with its `PlaybackEndReason` |

`PlaybackSession.metrics()` returns the session's measurements: buffering,
segment loads and evictions, memory, frame queries and outbound queue (see
[playback diagnostics](diagnostics.md#playback-diagnostics)).

### Why a session ended

`PlaybackCompleted.reason()` tells an integration how to react, for example
whether to restore a viewer or to tell them something:

| Reason | Final status | Who ends the session | Delivered |
|---|---|---|---|
| `CLOSED` | `CLOSED` | the integration, through `close()` | event executor |
| `VIEWER_DISCONNECTED` | `CLOSED` | the framework, when the viewer leaves the server | server thread, synchronously |
| `RUNTIME_SHUTDOWN` | `CLOSED` | the framework, when it is disabled | server thread, synchronously |
| `FAILED` | `FAILED` | a playback failure; `failureCode()` says which | event executor |

Reaching the end of the recording is not a completion: the status changes to
`ENDED` and the session stays open.

Events may run off the Paper thread, so schedule Bukkit work on the server
thread. The two synchronous reasons are the exception: their listeners run on
the server thread, for `VIEWER_DISCONNECTED` inside the quit event while the
player is still online and before Paper saves it. An integration that changed
the player for the playback (inventory, game mode, location) restores it right
there, in the same tick; `reason().deliveredSynchronously()` tells the two
cases apart ([where to restore](#where-to-restore)). Such listeners must not
block. A session that is still opening when its viewer
leaves fails to open; its `open` stage completes exceptionally and no
completion is published.

Plugins that depend on the framework are disabled before it, so they do not
receive `RUNTIME_SHUTDOWN` for their own sessions: close them and restore their
viewers in their own `onDisable`. `RUNTIME_SHUTDOWN` reaches listeners of
plugins that are still enabled, for example when the framework alone is
disabled.

Close sessions when a viewer leaves the replay environment or your plugin
disables; this releases the replay bridge, buffers, and cache leases
deterministically. The framework closes them itself when the viewer leaves the
server.
