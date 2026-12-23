# Argus: virtual observers

Argus is the observer system that supplies every recording with its scene.
Instead of recording whatever happens to reach connected players, a
recording owns its own packet recipients, **eyes**, which the server treats
like players for chunk and entity delivery but which no player, plugin or
player count can see.

This document describes how eyes work, where they are placed, how the
packets of several eyes become one scene, and which packets come from other
sources. The resulting stream is stored in [tracks](recording-tracks.md).

## Terms

| Term | Meaning |
|---|---|
| eye | one virtual observer: a packet recipient that belongs to a recording |
| fixed eye | an eye at a planned position that covers part of a region |
| companion | an eye that follows one player through a world |
| watch | the set of eyes of one recording, opened and closed with it |
| scene | what the eyes of one watch see in one world, without duplicates |
| ear | a real player connection that contributes packets eyes never receive |
| coverage | the area a watch currently sees, used for checkpoints |

## Why the scene does not come from players

A recording built from the packets of connected players has gaps that no
packet definition can close:

- a player never receives its own entity, so its movement, equipment and
  animations would have to be reconstructed;
- the server tears down and rebuilds the view of a dying or respawning
  player;
- nothing is recorded while no player is online or near; and
- every packet arrives once per recipient and must be deduplicated by
  content.

An eye sees every player the way another player would, its view is never
torn down, and it exists whether anyone is online or not.

## Sources of a recording

```mermaid
flowchart LR
    subgraph server["Paper server thread"]
        eyes["Eyes of the watch<br/>chunks, blocks, entities"]
        sampled["Sampled world state<br/>time, weather, border, spawn"]
        subjects["Sampled subject state<br/>entity inventories"]
        sends["Server sends<br/>sounds, level events, block progress"]
    end
    subgraph netty["Player connections"]
        ears["Ears<br/>public chat"]
        own["Own state<br/>inventory, health, experience"]
    end

    eyes --> merge["Scene merge<br/>reference counts and identity"]
    merge --> route["Typed capture targets"]
    sampled --> route
    subjects --> route
    sends --> route
    ears --> route
    own --> route
    route --> tracks["Tracks of the recording"]
```

Each source covers what the others cannot. Everything captured names the one
[track](recording-tracks.md#capture-events) it belongs to, so each kind of
packet has exactly one source and no scene change is recorded twice. Scoreboard and player-list
values are global scene values and can only enter the global track.

| Source | Delivers |
|---|---|
| eyes | everything the chunk system and the entity tracker send: chunks, light, blocks, block entities, entity spawn, movement, metadata, equipment, attributes, removal |
| sampled world state | the values of a world and of the server: spawn, border, clocks, weather, boss bars and the player list, see [ambient packets](#ambient-packets) |
| sampled subject state | the inventories of players every tick, of entities and of container blocks, see [subject state](#subject-state) |
| ears | chat that every online player received |
| own state | the recipient's own health and experience, kept in its track |
| server sends | the sounds, level events and block-breaking progress the server sends around a position or from an entity, taken where it sends them, also those it keeps from the acting player |

Every packet that no eye received is published once for each watch that
covers it, see [the watch is the boundary](#the-watch-is-the-boundary). A
player connection publishes only packets no eye can receive. Scene packets
it receives, and packets that describe one player's own view, such as its
chunk cache center or a position correction, are dropped in the capture
bridge, because every scope is observed by Argus.

## The eye

A version adapter's `ArgusEye` creates a `ServerPlayer` that is never added to its
level and never added to the player list. It is registered with exactly two
server systems:

| System | Registration | What it delivers |
|---|---|---|
| Moonrise chunk loader | `RegionizedPlayerChunkLoader.addPlayer` | chunks, light, block and block-entity changes, view center and radius |
| Nearby-player map | `NearbyPlayers.addPlayer` | everything the entity tracker sends: spawn, pairing data, movement, metadata, equipment, attributes, removal |

Its connection has no socket. `Connection.send` hands each packet object to
Argus on the server thread, in server order, before any encoding.

A level only ticks the chunk loaders of listed players and pauses entity
ticking after 300 ticks without them. Argus therefore drives the loader of
every eye itself and resets the level's empty timer once per tick.

### Imperceptibility

No client is ever told about an eye. It is not an entity, so the tracker
never sends it, and it is not in the player list, so there is no tab entry,
join message, player count, `/list` entry or `@a` match. It has no hitbox and
cannot be targeted, damaged, pushed, ridden or selected with `@e`.
`Bukkit.getOnlinePlayers()`, `World.getPlayers()` and the level's player
list stay unchanged.

Server-side code can still notice an eye in two places:

- `PlayerTrackEntityEvent` fires with the eye's Bukkit handle when a plugin
  listens for it.
- The chunks an eye observes stay loaded and simulated: blocks, redstone,
  fluids and entities in them tick even when nobody is there. The budgets in
  [options](#options-and-budgets) bound it.

Eyes are in spectator mode, which natural mob spawning and random ticks
exclude, and which Spigot's entity activation range does not count: it
activates the entities near real players only, so mobs of an empty arena are
mostly inactive. A recording shows what the server simulates, not what an
active arena would do.

Players hidden from others (vanish, `hidePlayer`) are recorded: the eye is a
neutral observer outside the visibility rules. A recording shows them with
their position and inventory.

## Where eyes stand

A recording scope consists of worlds, cuboid regions and a chunk-loading
policy. An eye has a position, a view distance and, per entity type, a
tracking range measured horizontally from its position. Argus turns the one
into the other.

### Regions: a lattice of fixed eyes

`LatticeEyePlacement` covers the chunk rectangle of a region with equal
cells and puts one fixed eye at the center of each cell. A cell is small
enough that its corners, the points farthest from its eye, are still within
reach:

```text
reach     = min(smallest entity tracking range, (maxViewDistance - 1) * 16)
cell side = reach * sqrt(2)
eyes      = ceil(width / cell side) * ceil(depth / cell side)
```

One chunk of the view distance is kept as margin, because an eye does not
stand on a chunk center and the area the server sends is round. Each eye
then gets the smallest view distance that reaches its cell corners, so the
lattice loads little beyond the region itself.

Example: a 160 x 96 block arena with Paper's default tracking ranges, whose
smallest is 32 blocks for miscellaneous entities, and the default largest
view distance of 8. The reach is 32 blocks, so a cell may be 45 blocks wide,
and the arena needs 4 x 3 eyes. Each cell is 40 x 32 blocks; its corners are
25.6 blocks from its eye, which gives every eye a view distance of 3.

![Twelve fixed eyes over a 160 by 96 block arena. Each eye stands at the center of a 40 by 32 block cell and reaches its corners at 25.6 blocks, inside the 32-block tracking range. Together the eyes load 154 chunks around the 60-chunk arena.](images/argus-fixed-eyes.svg)

The eyes load a margin of two to three chunks around the arena. Whatever
happens there is part of the recording too, see
[the watch is the boundary](#the-watch-is-the-boundary). Small arenas need
one eye. Overlapping reach costs nothing in the stream,
because the [scene merge](#one-scene-from-many-eyes) publishes every chunk
and entity once.

### Worlds: companions

A world has no position to plan from, so eyes follow players instead. A
scope follows players when it names worlds, or when it names neither worlds
nor regions:

| Scope | Fixed eyes | Companions for |
|---|---|---|
| regions only | per region | nobody |
| worlds | per region, if any | the participants in those worlds, or every player there without participants |
| empty | none | the participants, or every online player without participants |

A companion uses its player's view distance and moves with its player, but
does not share the player's fate:

![A companion follows its player in the overworld, waits at the place of death until the respawn, lingers after a logout and comes back to the same player, closes at a portal, and a new companion follows the player in the nether until the grace period after a logout expires.](images/argus-companion-lifecycle.svg)

- **Following:** the eye moves to its player every tick.
- **Waiting:** the eye stays at the place of death, so the death, the
  dropped items and the player's removal are recorded completely.
- **Lingering:** the eye stays where the player was last seen for the
  grace period, 30 seconds by default. A returning player gets the same eye
  back.
- A world change closes the eye and opens a new one in the other world. The
  recording then holds both worlds; see [worlds](#worlds).

Because a companion sees exactly what its player would load, it loads
nothing the player would not have loaded, except while waiting and
lingering.

### What stays loaded

An eye loads and simulates the chunks it observes, like a player does.
Fixed eyes therefore keep their regions running for the whole recording,
also while nobody is there. Companions load only what their players load.

The scope's `ChunkLoadingPolicy` applies to checkpoints: with
`PRELOAD_SCOPE` the checkpoint loads, and generates where they are missing,
every chunk of the coverage; with `LOADED_ONLY` it contains only chunks that
are already loaded. A checkpoint reads its chunks over several ticks (see
[checkpoints](recording.md#checkpoints)).

### Options and budgets

`ObserverOptions` is part of `RecordingOptions` and set per recording:

```java
RecordingOptions options = RecordingOptions.builder()
        .checkpointInterval(Duration.ofSeconds(30))
        .observers(ObserverOptions.builder()
                .gracePeriod(Duration.ofSeconds(10))
                .maxViewDistance(6)
                .maxEyesPerRegion(16)
                .maxCompanions(40)
                .build())
        .build();
```

| Option | Default | Effect |
|---|---|---|
| `gracePeriod` | 30 s | how long a companion lingers; zero closes it at once |
| `maxViewDistance` | 8 | the largest chunk radius of one fixed eye, 3 to 32; larger means fewer eyes and more chunks around the region |
| `maxEyesPerRegion` | unlimited | a region that needs more eyes fails the start of the recording |
| `maxCompanions` | unlimited | players beyond the budget are not followed and are reported in the log |

## One scene from many eyes

All eyes of a watch feed one scene per world. Packets arrive as objects on
the server thread, so merging is exact and never compares payloads. Every
clientbound packet definition declares one `PacketDistribution`, and each
kind has its own rule:

| Kind | Examples | Rule |
|---|---|---|
| `BROADCAST` | movement, metadata, equipment, animations, block updates | the server hands the same object to every recipient: publish it on first sight, drop the same object from further eyes |
| `VIEW_MEMBERSHIP` | chunk load and forget, entity spawn, entity removal | count per chunk and per entity: publish the load when the first eye gains it, the unload when the last eye loses it, drop everything in between |
| `VIEW_LOCAL` | chunk cache center and radius, simulation distance, chunk batches | describes one eye's view; never part of the scene |
| `PLAYER_ONLY` | sounds, particles, chat | eyes never receive it; it comes from the server sends or from ears |

The reference counts are the scene model. They make overlapping eyes free
of duplicates, keep an eye opening or closing invisible in the replay, and
give moving companions correct load and unload behavior.

![An entity walks through the overlapping views of eye A and eye B. Its spawn is published when the first eye gains it, the second spawn is dropped, a movement packet both eyes receive is published once, and the removal is published when the last eye loses it.](images/argus-scene-merge.svg)

The tracker sends a new entity and its initial state as one bundle. When
another eye already holds the entity, the whole bundle is dropped, not only
the spawn.

### The watch is the boundary

Every watch has scenes of its own, and each scene packet carries the
identity of its watch. A recording accepts every packet of its own watch
and none of another, and the core does not look at a packet's position. A
region recording therefore contains its regions plus the margin its eyes see.

Packets the server hook or a player connection deliver have no eye. Argus
assigns them to the watches whose coverage contains their position. A packet
of a whole world goes to the watches whose coverage is in that world, and one
that applies in every world, such as chat, to the watches that cover
anything. Stream and checkpoint so share one boundary.

Filtering scene packets one by one by position would corrupt movement. The
tracker sends entity movement as steps relative to the last position:

![An entity moves in four relative steps of 0.4 blocks. Filtering by position drops the step above the region, and the client stays 0.4 blocks behind for good. With the eyes as the boundary every step is kept and the client matches the server.](images/argus-relative-movement.svg)

One dropped step leaves every later position wrong until the server happens
to send an absolute one. With the eyes as the boundary, an entity that
leaves is removed by the server and spawned again when it returns.

Two overlapping recordings each have a complete scene. Closing one leaves
the other untouched.

## Coverage and checkpoints

A watch reports its coverage: one rectangle per open eye, over the full
height of its world, refreshed every tick. Every checkpoint asks for it at
the moment it is taken; the first checkpoint is taken once the watch is
open, so it asks like every other.

A watch without an eye covers nothing. A scope that names a world, or
nothing, asks for what its players see there, not for the world itself: while
none of them is online, or once the last of them has been gone for longer
than the grace period, no packet of a place is recorded, every subject and
container has left the recording, and a checkpoint holds the global values
only. A replay may therefore start, end or pause without a world; a viewer
is placed where it [first shows something](playback.md#place-the-observer).

A checkpoint and the stream that follows it must describe the same area,
otherwise a seek would restore a scene the following packets do not fit.
The checkpoint area is a rectangle while an eye receives a rough circle, so
a checkpoint can hold entities in its corners that no eye tracks. Such
entities stay where they were until they come into an eye's range.

## Ambient packets

An unlisted recipient does not receive what the server distributes through
the player list or a level's player list: sounds, level events, particles,
block-break progress, explosions, weather, time and player profiles. Listing
the eye would deliver them, but would make it an online player for Bukkit
and every plugin: player count, tab list, scoreboards, anti-cheat. It would
also not remove the range limit of these packets (16 blocks for sounds, 32
for particles, 64 for level events and explosions).

Eyes therefore stay unlisted, and ambient packets come from two sources.

**Watch values.** State that the server only sends to listed players is read
on the server thread and emitted as native packets. This works with no player
online. Each value, such as the weather, is described once (`WatchValue`):
how it is read, and which packets give a client that value. The world spawn,
the world border, the world clocks, the weather, the ticking and the boss bars
are values of a world; the player list and the scoreboard of the scene are values of the
server and go to the global track. When a world joins a recording every value is written completely;
afterwards a value is written when it changes. The world clocks are written
once per second like the server does, and at once when a command sets one or
its rate changes. Checkpoints store the same packets, so a seek also
restores the weather. The ticking is whether the server froze its ticking
(`/tick freeze`) and its rate. In playback the recording's clocks keep their
rate and the viewer's client counts them on with its own ticking, which the
playback owns (see [pause and speed](playback.md#pause-and-speed)), so the time
of day follows a pause and the playback speed. Copies of these packets that players receive are
dropped (`RecipientCopies.deliveredByScene`). A client moves a resizing
border by itself, also while a replay is paused.

**Boss bars.** The server keeps no list of its bars, so the server hook names
each one when a player is shown it. A bar is in the scene of a world while it
is visible and one of its players is inside the watch's coverage of that
world; every bar kind counts, `/bossbar`, wither, dragon, raid and plugin
bars. A bar a plugin shows to one player for personal purposes is therefore
recorded while that player is in the coverage: the server does not say
whether a bar is public.

**Ears.** Only public chat is captured from the connections of real players.
Sounds, particles, explosions, level events, block events and block-break
progress come from the [server's sends](#server-sends).

## Server sends

The server sends the sounds and level events of a position, and the progress
of a block being broken, to the listed players around it, and not to the
player who caused them, because that client plays them itself. An eye is not
listed, so it never receives them, and with nobody else in range neither does
any ear. Steps, eating, breaking, placing, doors, tools and buckets all
travel this way.

The adapter takes them where the server sends them. `replay-adapter/server-hook`
is a Java agent of the JDK alone. It reports an event from each of these methods:

| method | what passes it |
|---|---|
| `PlayerList.broadcast` | sounds and level events around a position |
| `ServerLevel.destroyBlockProgress` | block-breaking progress |
| `ChunkMap.TrackedEntity.sendToTrackingPlayersAndSelf` | the sound of `World#playSound(Entity, ...)` |
| `ServerBossEvent.addPlayer` | every boss bar a player is shown |
| `ServerLevel.sendParticlesSource` | particles, taken when they are addressed to everyone in the world |
| `ServerLevel.explode0` | an explosion, once it has worked out its blocks |
| `WitherBoss.customServerAiStep`, `EnderDragon.tickDeath`, `EnderEyeItem.useOn` | the sounds of a wither that appears, a dragon that dies and an end portal that opens, in every world while the game rule `global_sound_events` is on |
| `Raid.playSound` | the horn of a raid |
| `CraftWorld.playEffect` | the effects of `World#playEffect` |

Two more methods are changed for the eyes alone, and they send nothing
anywhere: `ChunkPacketBlockControllerAntiXray.shouldModify` answers `false`,
and `ChunkMap.TrackedEntity.updatePlayer` reads the vertical tracking range as
off, when the player is an `Observer`. The server player of an eye has that
type, so an eye is sent the world as the server has it, and the checkpoint,
which reads the same world, agrees with the stream. Real players are not
affected.

The methods that change state a recording keeps are listed under
[state changes](capture-source-policy.md#state-changes-from-the-server).

An event is a record of `ServerEvent` and reaches the plugin through
`ServerHook`, which the server and the plugin share on the bootstrap class path
and which never lets a failing listener affect the server. A `HookPoint` says
which method reports it, where in the method and with which values;
`HookTransformer` writes the bytecode. `NmsServerReports` says what the event
means to a recording, and does not compile while it leaves one out.

**Loading.** The server is started with the agent:

```
java -javaagent:replay-server-hook.jar -jar paper.jar nogui
```

The agent changes the methods while the server loads their classes, so
nothing is attached to a running server. The jar names itself on the bootstrap
class path: keep the file name `replay-server-hook.jar`, otherwise Java stops
at startup. Without the agent, with the one of another release, or when a method
does not have the expected signature, the plugin says so and disables itself. There is no other way to
load the hook, and there is no recording without it.

**Source.** The hook is the only source of these packets. The bridge publishes
each one once, in the world of the event, whether nobody, one or several
players were in range. Copies that players receive of the same kind of packet
are dropped, because the server sends the same packet to one player when a
plugin plays a sound for that player only. Which plugin calls count is set out
in the [capture source policy](capture-source-policy.md#the-servers-sends). A packet an eye delivers, or one
that is recorded from the scene only, is not taken.

## Subject state

The scene shows what every client sees of an entity. Some state is visible
only to the entity itself or to whoever opens it: a player's inventory, its
health and experience, the chest of a llama. Argus records it per subject,
in a track of its own:

- Argus reads a player's inventory and selected slot every tick and
  publishes the slots that changed. The player's own connection is not
  enough: in creative mode and while a chest is open the server does not
  send the player every change of its inventory.
- A player's health, food and experience are always sent to the player.
  Those packets are captured from its connection and routed to its state
  track.
- Nobody receives an entity's inventory unless they open it. The server
  hook tells Argus when the server changes it (see
  [state changes](capture-source-policy.md#state-changes-from-the-server)),
  and Argus reads it in the next tick and publishes the native packets when
  it changed. Every entity of the coverage is seen every tick, so the tick
  it comes and goes is exact.
- The effects of an entity are sent only to the player who has them and to who
  rides it. The server hook reports each change, and it is recorded at once in
  every scene that shows the entity, and in the track of a player.
- When a subject comes into a watch's coverage, its complete state is
  published, so its track can be started at any checkpoint.
- Containers such as chests are read completely when their chunk is loaded
  and in the coverage, and after that one block at a time, in the tick after
  the server changed it. They are recorded in one container track per
  world.

Which entities have such state, and how playback reads it, is described in
[recording tracks](recording-tracks.md#subjects).

## Worlds

A recording can span several worlds, because companions follow players
through portals. Every world is recorded in tracks of its own; chat, the
tab list and other world-wide packets go to the global track and apply
everywhere.

A client can show one world at a time: a chunk of another dimension has a
different height and breaks the client's connection. Playback therefore
sends a viewer the global track and the tracks of one world. It starts with the
world of the anchor the viewer is placed at and switches when the
integration calls `PlaybackSession.switchWorld(...)`, which also lets it move
the viewer into a world of the new dimension. The recorded dimension is part of
the replay, so playback refuses a viewer world that cannot show it; see
[playback](playback.md#worlds-and-recorded-players).

## Playback center

A client keeps only the chunks around the center its server announces.
Chunk cache center and radius are therefore view-local: recorded copies are
dropped, and the playback gate passes the viewer's own live packets, so the
client's center follows the viewer. A viewer who moves far away and back
loses the chunks it left until the next seek.

## Measurements

Measurements depend on the server version and build; each
[adapter document](adapters/README.md) lists its own.

## Limits

- **Private sounds and effects.** A sound a plugin plays for one player, such
  as a kill confirmation, is not recorded, because it does not pass the hook.
  Neither is `/playsound`, nor an Adventure sound without a position or with
  `Emitter.self()`. Particles a plugin or `/particle` sends to named
  receivers, and `stop_sound`, are private in the same way.
- **Packets for selected players.** What a plugin shows to specific players
  only, such as holograms hidden by default or per-player block changes,
  never reaches an eye. A packet a plugin sends to every player in a loop can
  reach an eye too; of the packets for listed players, only chat is taken
  from the connections, and it counts as public only when every online player
  received it.
- **Checkpoint corners.** See [coverage and checkpoints](#coverage-and-checkpoints).
- **Overlapping recordings** encode the packets they share once each.
- **Server thread.** Scene packets are encoded on the server thread.
- `PlayerTrackEntityEvent` fires for eyes.

## Implementation

Everything except the eye itself is shared by all adapters.

| Part | Module | Role |
|---|---|---|
| `SceneObservation` | `replay-adapter:api` | core boundary: open and close a watch per recording |
| `Argus`, `ArgusWatch` | `paper-common` | plans eyes for a scope, drives them every tick, publishes the scene |
| `ArgusScene`, `WorldScene` | `paper-common` | reference counts and broadcast identity per watch and world |
| `GlobalValues`, `WatchValueSource`, `BossBarValue`, `PlayerListValue`, `BossBarRegistry` | `paper-common` | writes the values no eye receives when they change; `GlobalValues` publishes only to `GlobalSceneSink` |
| `EyePlacement`, `LatticeEyePlacement`, `EyeSpec` | `paper-common` | where fixed eyes stand |
| `PlayerAnchor` | `paper-common` | where a companion stands and how far it sees |
| `SubjectSample`, `SubjectStates`, `BlockStates` | `paper-common` | sampled subject state and block state; each publishes only to its own typed sink |
| `ArgusSinks` | `paper-common` | collects `GlobalSceneSink`, `WorldSceneSink`, `SubjectStateSink` and `BlockStateSink` |
| `ArgusPlatform`, `ArgusEye`, `WatchValue` | `paper-common` | the interfaces one Minecraft version implements |
| `PaperCaptureBridge`, `CaptureOrder`, `CaptureStateIndex`, `CaptureHooks` | `paper-common` | publishes the scene, player-only packets and state through the packet definitions, in one capture order |
| `NmsArgusPlatform`, `NmsArgusEye`, `NmsAmbientValues`, `NmsSubjectStates`, `NmsCaptureHooks` | `paper-nms` | the access to the Minecraft server, compiled for every version |

The core opens a watch when a recording becomes active and closes it when
the recording leaves the active set. Eyes open on the next server tick.
Closing an eye publishes the unloads of whatever only it was holding.

## Version contract

One adapter serves one Minecraft version and its hotfixes. Everything that does
not use Minecraft classes lives in `paper-common`, `replay-adapter:api` and the
core and is inherited: Argus with its placement, merging and lifecycle, the
server hook, the clientbound definition catalog, the channel handlers,
the capture and playback bridges, checkpoint assembly, scope routing and
tracks.

A version adapter provides:

| Part | Contract |
|---|---|
| Protocol registry | discovery of the live packet registry |
| Native codec | encoding and decoding of the version's packets |
| Clientbound definitions | one per PLAY clientbound packet: playback policy, capture context, distribution, scene membership, recipient copies and recipient state |
| `ArgusPlatform` | the eye, sampled world and subject state, the online players, the native packets Argus builds |
| `CaptureHooks` | the live codec, connection identity, unbundling, Paper's connection hook, the native dimension, level and block-breaking packets for the shared capture bridge |
| `SnapshotSource`, `CheckpointCodec` | the detached state of a coverage as native packets, and their encoding |
| `PlaybackHooks` | per viewer: the codec, the classification of live packets, rewriting, view reset, the scene and the interaction handler |
| `RecordedContent` | what recorded packets mean, without a player connection: the scene of a world, subject and container state, the places for a viewer |
| `SceneDecoder` | the changes a recorded packet makes to the shared `SceneModel` of entities, players and containers |

The [adapter index](adapters/README.md) lists the adapters that implement
this contract. Each version module owns its packets and what its server names
or shapes differently. The other parts are written once, in the module
`replay-adapter:paper-nms`, and compiled in every version module against that
version's server.
