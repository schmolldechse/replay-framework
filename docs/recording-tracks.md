# Recording tracks

A recording is a set of **tracks**, the way a media container holds video,
audio and subtitle tracks. Each track is a time-ordered stream of packet
frames with its own segments, index and checkpoints. What belongs to a whole
stream, such as its world, is stored once on the track instead of on every
frame.

Tracks keep different kinds of data apart. Playback reads the scene the
viewer watches and nothing else; the inventory of a player or the scene of
another world is read only when someone asks for it.

## Track types

| Type | One per | Contents | Read during playback |
|---|---|---|---|
| `replay:global` | recording | what applies in every world: chat, tab list, player profiles, scoreboard and teams | always |
| `replay:terrain` | world | the chunks of one world: blocks, light, biomes and block entities | the viewed world |
| `replay:world` | world | everything else in the scene of one world: entities, effects, boss bars, time, weather, border | the viewed world; other worlds when their players are asked for |
| `replay:subject` | subject | the state of one subject that the scene does not show | when the subject's state is asked for |
| `replay:container` | world | the contents of the containers of one world: chests, barrels, furnaces and more | when a container's contents are asked for |

A recording has exactly one `replay:global` track, which exists from the
start. Every other track is created by its first frame or by the first
checkpoint that has something for it.

Terrain has a track of its own because it is nearly all of what a replay
stores, hardly changes and is needed by nobody but the viewer who watches
that world. Finding out who is in another world reads the `replay:world`
track alone.

### What a track type is

`TrackType` describes a type once: its identifier, the record that describes
a track of it, how that record is stored in the manifest, and what its frames
are:

| `Content` | Frames are | Who reads them |
|---|---|---|
| `SCENE` | packets that show the viewer the scene | the timeline |
| `STATE` | packets that describe a state nobody sees in the scene | queries |
| `OWN` | anything else, defined by the feature the type belongs to | that feature |

Each description is a record of its own (`GlobalTrack`, `TerrainTrack`,
`WorldTrack`, `SubjectTrack`, `ContainerTrack`) and has only the fields its
type needs. `TrackKey` identifies a track within a recording. `TrackTypes`
lists the types a reader knows.

`TrackSpec`, `TrackType` and the capture target `TrackTarget` are open, so
a track type can be added without changing any of the existing ones:

1. a record that implements `TrackSpec`, and its `TrackType` with the
   feature it belongs to;
2. a `TrackTarget` for the frames it captures;
3. a reader for its content: a subclass of `StateTracks` for a state, or
   the feature's own code for `OWN` frames.

The recording writes it like any other track, the replay analysis checks it
and the viewer shows it. A framework that does not know the type plays the
replay without it when its feature is optional
(see [format versioning](format-versioning.md#manifest)). The tests prove this
with `NoteTrack`, a type no code of the framework knows.

### Example

A recording of two players who travelled from the overworld into the nether,
while a few chest minecarts and donkeys were in view, consists of these
tracks:

| ID | Type | Of |
|---:|---|---|
| 0 | `replay:global` | |
| 1, 2 | `replay:terrain`, `replay:world` | `minecraft:overworld` |
| 3, 4 | `replay:subject` | the two players |
| 5 to 9 | `replay:subject` | five chest minecarts |
| 10, 11 | `replay:subject` | two donkeys with chests |
| 12, 13 | `replay:terrain`, `replay:world` | `minecraft:the_nether` |

A viewer in the nether reads tracks 0, 12 and 13; the overworld stays
untouched until the viewer switches to it.

## Capture events

What an adapter captures is a `CaptureEvent`: a `CapturedPacket`, or a
`SubjectPresence` that says a subject came or left. Every event names exactly
one `TrackTarget`, so it can never belong to two tracks:

| Target | Track |
|---|---|
| `Global` | `replay:global` |
| `Terrain(world)` | `replay:terrain` of that world |
| `World(world)` | `replay:world` of that world |
| `Subject(subject)` | `replay:subject` of that subject |
| `Container(world)` | `replay:container` of that world |

- A packet names a subject when its definition declares it as the
  recipient's own state (`RecipientState`), when it is a configured
  viewer-local payload that is kept as perspective data, or when Argus
  sampled it for an entity.
- A packet belongs to a container track when Argus read it from a container
  block; see [containers](#containers).
- A packet is global when its definition says it is world-wide, or
  when Argus reads a server value such as the tab list or the scoreboard.
  The scoreboard and teams never enter a subject track.
- Every other packet belongs to the world it was observed in: to its terrain
  when its definition says so (chunks, light, biomes, block changes and
  block entities), and to its scene otherwise.

Argus splits its observation into typed parts: `GlobalValues` reads server
values and writes only to `GlobalSceneSink`; `WorldScene` reads eyes and world
values and writes only to `WorldSceneSink`; `SubjectStates` writes presence
and state only to `SubjectStateSink`; `BlockStates` writes container state
only to `BlockStateSink`. `ArgusSinks` collects the four sinks, so each part
can only publish the kind of observation it owns.

Each track has its own segment writer and rotates its segments
independently under the recording's `ReplayBudget`.

## Subjects

A subject is anything with state of its own. It is identified by kind and
UUID. The manifest also keeps what a person reads: the `label` is the name
someone gave the subject (a player's name or an entity's custom name, empty
when nobody named it), and an entity track has a `type` such as
`minecraft:donkey`. Reports and the inspector build the text from these
([naming](diagnostics.md#privacy-of-diagnostics)).

| Subject kind | Identity | State recorded |
|---|---|---|
| `PLAYER` | profile UUID | inventory with armor and off hand, hotbar and selected slot, health, food and saturation, experience |
| `ENTITY` | entity UUID | the inventory of villagers, wandering traders, piglins and allays; the content of chest and hopper minecarts and chest boats; the chest of donkeys, mules and llamas |

The scene already shows what every client sees of an entity: equipment,
health where the client gets it, effects, flags and type-specific metadata.
A `replay:subject` track holds only what no client sees without
opening the subject or being it.

Not recorded: the item a player holds on its cursor, its abilities, and the
contents of an ender chest. The contents of chests and other container
blocks are recorded per world, see [containers](#containers).

### State sources

A subject track is filled by one of two sources. Both produce the native
packets the server sends a client that views the subject, so a subject track
is packet-based like every other track of the framework.

- **Observed.** The server always sends a player its health, food and
  experience. The player's own `set_health` and `set_experience` describe
  their recipient and go to its track.
- **Sampled.** The adapter's `SubjectStates` (Argus) reads the state on the server thread
  and emits packets when its signature changed. They are recorded although
  capture takes none of these types from network traffic (see
  [capture source policy](capture-source-policy.md)):
  - a player's inventory and selected slot **every tick**, as
    `container_set_slot` for each changed slot of window 0 and
    `set_held_slot`; more than 12 changed slots become one
    `container_set_content`. The server does not tell a player about every
    change of its own inventory: in creative mode the client sets its slots
    itself, and while a chest is open the inventory is updated through the
    chest's window. Reading the inventory records every change within one
    tick.
  - an entity's inventory in the tick after the server changed it, as one
    `container_set_content`, because nobody receives it unless they open the
    entity. A put and a take within one second are two states.

### Presence

Whether a subject belongs to a recording is decided in one place: the
watch's `SubjectStates` (Argus). When a subject comes into the coverage, it is
published as present and then its complete state; when it leaves the
coverage or disconnects, it is published as gone. Neither is a packet. The
recording notes them in the subject's track as **presence**: the intervals of
replay time in which the subject was part of the recording, written to the
manifest (`"presence": [{ "fromNanos": 0, "untilNanos": 5000000000 }, …]`; a
stretch without `untilNanos` lasts to the end).

Everything else follows that decision:

- The state packets a player's own connection receives are recorded for the
  recordings that keep the player, and only while they do.
- A checkpoint holds the state of exactly the subjects the watch keeps when it
  opens. A subject that is away has no checkpoint content at the barriers, so
  those barriers have an anchor without a checkpoint file (see
  [checkpoints](#checkpoints-across-tracks)).
- A state query reads nothing outside the presence: at a position that lies in
  no interval the subject has no state, and within an interval only what was
  recorded since the interval began counts, so state left from an earlier
  stretch is never shown.

Blocks have no presence. A chunk that leaves the coverage or unloads gets a
removal for each block the recording knew in it, in the container track,
and the chunk is read completely when it returns.

## Containers

Blocks hold items too: chests, barrels, shulker boxes, hoppers. Nobody
receives their contents without opening them, and a world can hold
thousands of them. They are therefore not subjects with a track each, but
share one `replay:container` track per world, in which every frame names
its block.

| Recorded | Not recorded |
|---|---|
| chests, trapped and copper chests, barrels, shulker boxes, hoppers, dispensers, droppers, crafters, furnaces, blast furnaces, smokers, brewing stands, chiseled bookshelves, shelves, decorated pots, jukeboxes | ender chests, whose contents belong to the player who opens them |

- **Packets.** A container's contents are one native `block_entity_data`
  packet: position, block entity type and the block entity's complete data,
  items included. The server sends the same packet to clients with less
  data; the recording keeps all of it and never replays it to a viewer. A
  container that is gone is recorded as a `block_update` to air at its
  position.
- **Double chests.** Each half is recorded on its own and names its other
  half and its side in its data, so playback returns both as one container
  of 54 slots, the right half first, as the game shows it.
- **Reading.** The adapter's `BlockStates` (Argus) reads a chunk of the
  watch's coverage completely once, when it is loaded. After that it reads a
  block only in the tick after the server changed it (see
  [state changes](capture-source-policy.md#state-changes-from-the-server)),
  so a change and its reversal within a second are two states. A container
  is published when it is new to the recording or its contents changed; a
  chunk that leaves the coverage or unloads is forgotten and read completely
  when it returns.

## Checkpoints across tracks

At every checkpoint barrier, every track writes a checkpoint: the packets a
client needs to start that track at that moment. The
checkpoint is read over a window of ticks and describes where the window
closes: the frames the stream wrote meanwhile are folded into it (see
[checkpoints](recording.md#checkpoints)).

| Type | Checkpoint contents |
|---|---|
| `replay:global` | the tab list, all online player profiles and the recorded scoreboard with its teams |
| `replay:terrain` | every chunk of that world within the coverage, with its block entities |
| `replay:world` | the scene of that world within the coverage, including the boss bars with a player in it |
| `replay:subject` | the complete state of its subject, built like the packets a client receives on join or when opening the subject; an online player is included even when a world change leaves it outside every selected chunk |
| `replay:container` | the contents of every container of that world within the coverage |

`CheckpointTask` has one variant per type, and the snapshot returns one
contribution per track. Empty contributions create no track, while the first
one with content creates it just like a captured frame.

### Parts and bases

The state in a checkpoint consists of **parts**, each with a key. Terrain has
one part per chunk; the other tracks have a single part. A large state is
mostly the same from one barrier to the next, so a checkpoint may name an
earlier one as its **base** and store only the parts that differ; a part that
is listed without frames is taken from the base.

- A state below 64 KiB is always stored completely, because a base would cost
  a second read and save next to nothing.
- Once the changes make up more than a quarter of the state, the checkpoint
  is stored completely and becomes the base of those that follow.
- A base has no base of its own. A seek therefore reads at most two
  checkpoint files of a track.

All tracks share one persisted `BarrierTimeline` in the manifest. Every
barrier has one ordinal and one replay time for the entire recording. Each
track's index holds one anchor per barrier with its own segment position and
offset, and says whether a checkpoint file exists there
(`checkpointStored`). A checkpoint file exists only for a barrier at which
the track had content. A track that had no content, such as one created later
than the barrier or a subject outside the coverage, has the anchor and no
file, and playback reads that as an empty checkpoint without fetching
anything. A track created later gets the anchors of the barriers before it,
so every index starts at ordinal 0 and every track has the same number of
anchors. The figure under [playback](#playback) shows a nether track without
checkpoint files before its first packet.

Playback seeks on the shared `BarrierTimeline`, not on a reference track's
index, and answers barrier *n* with the checkpoint of ordinal *n* of every
track it reads, or an empty one where the anchor stores none. The scene, the
state queries and the lookup of players in other worlds all use the same
barriers.

The index holds nothing else about frames: no entry per frame, only the
anchors and, for every segment, the time window and the number of frames it
covers. A seek finds its barrier by binary search over the shared barrier
timeline, and resolves the barrier ordinal in each track's anchors; the
windows decide which segments a time range needs. The size of the index
follows the number of barriers and segments, not the number of frames.

A barrier lies where its checkpoint's window closes, a point allocated on the
server thread through the same ordering as captured packets. Every packet
ordered up to it belongs to the time before the barrier, every later packet to
the frames after it, so a checkpoint and its following frames never overlap;
the frames of the window are in both the stream and the checkpoint (see
[checkpoints](recording.md#checkpoints)).

## Frame format

Frames are written in segment and checkpoint format version 1 (see
[format versioning](format-versioning.md)):

| Field | Encoding |
|---|---|
| record length | VarInt |
| time | unsigned VarLong, nanoseconds since the previous frame of the segment |
| server tick | zigzag VarLong, ticks since the previous frame |
| sequence within the tick | VarInt |
| packet ID | VarInt |
| payload | the packet body |

The world is a property of the track, and every packet is a PLAY packet, so
neither is stored with a frame. The first frame of a segment is relative to
its start. A frame header takes 6 to 10 bytes, and segments are compressed on
top of that.

A checkpoint stores its state without times, because all of it applies at the
barrier. The frames of its window follow, with times that count from the
opening of the window. The time of a barrier is written once, in the
manifest.

The sequence is unique within a server tick across all tracks, so frames of
several tracks merge into one exact order by time, tick and sequence.

## Files

```text
manifest.json
diagnostics.json            optional feature "diagnostics", see diagnostics.md
tracks/<track-id>/index.bin
tracks/<track-id>/segments/<n>.segment
tracks/<track-id>/checkpoints/<n>.checkpoint
```

Segments and checkpoints are numbered with eight digits, for example
`tracks/11/segments/00000003.segment`.

The manifest names the adapter the recording depends on and what the
[numbers](format-versioning.md#manifest) in its payloads mean, lists
the tracks, and lists every file with its type, size and SHA-256 digest:

```json
{
  "format": 1,
  "requiredFeatures": [],
  "optionalFeatures": [],
  "replayId": "0219de34-7e9f-47df-84e7-b85035cb7f43",
  "adapterId": "paper-<version>",
  "protocolVersion": 776,
  "payloadVersion": 1,
  "numbers": { "packets": ["minecraft:bundle_delimiter"], "registries": { "minecraft:enchantment": ["minecraft:aqua_affinity"] } },
  "durationNanos": 235472855100,
  "barriers": [
    { "elapsedNanos": 0 },
    { "elapsedNanos": 30000000000 },
    { "elapsedNanos": 60000000000 }
  ],
  "tracks": [
    { "id": 0, "type": "replay:global" },
    { "id": 1, "type": "replay:terrain", "world": "minecraft:overworld" },
    { "id": 2, "type": "replay:world", "world": "minecraft:overworld",
      "dimension": { "type": "minecraft:overworld", "minY": -64, "height": 384 } },
    { "id": 10, "type": "replay:subject",
      "subject": { "kind": "entity", "id": "f5b00f08-9d7b-4a1e-bece-bf486047152f",
        "type": "minecraft:donkey", "name": "Rudi" },
      "presence": [ { "fromNanos": 0, "untilNanos": 61300000000 }, { "fromNanos": 90200000000 } ] }
  ],
  "files": [
    { "type": "CHECKPOINT", "path": "tracks/0/checkpoints/00000000.checkpoint",
      "sizeBytes": 3618, "sha256": "e748627d..." }
  ]
}
```

Every track carries a namespaced `type` and only the fields that type
defines. A `replay:world` track stores the dimension its world was in
(`type`, `minY`, `height`), read from the server when the track is created.
A client applies chunks with the height of its own dimension, so playback
shows a world only to a viewer in a world of the same height. No other type
has a dimension, and a `replay:world` track without one is not a valid
replay. A recording fails when the server knows no dimension for a world it
captures.

A `replay:subject` track stores its subject and its
[presence](#presence), in time order and without overlap. No other type has
one. The `replay:terrain` and `replay:container` tracks store the world they
belong to. A track of an optional feature also names that `feature`.

Track IDs are small integers assigned in order of creation. How the
manifest, the binary files and the adapter payload are versioned, and which
versions a framework reads, is described in
[format versioning](format-versioning.md).

## Playback

![Tracks with checkpoints every 30 seconds. A viewer in the nether seeks to 1:45: the timeline reads checkpoint 3 and the following frames of the global track and of the nether's terrain and world tracks. The overworld's world track is read only for the player list, player A's track only for a state query, and the donkey's track is not read.](images/recording-tracks-playback.svg)

- **Opening.** Playback reads the index of every scene track and checks it
  against the manifest: the segments of its windows and the checkpoint files
  of its anchors must be exactly the files the manifest lists. Segments are
  read only when their frames are needed, through the shared segment cache.
- **Scene.** `PlayedTracks` merges the global track and the viewed world's
  terrain and world tracks into one stream. A seek starts at the barrier
  before its target and reads the checkpoint of that ordinal from each track:
  terrain first, because a client needs the chunks before what is in them,
  then the global track, then the world.
- **World switch.** `PlaybackSession.switchWorld(...)` lets the integration
  move the viewer, plays the tracks of the other world and builds its scene
  at the current position, like a seek. The viewer's world must have
  the build limits of the recorded dimension (see below).

## Questions

A `ReplayMoment` answers what the replay says at a position. It is the same
whether it comes from a [replay opened for reading](reading.md) or from the
scene of a playback; both ask `ReplayContent`, which opens a track with the
first question about it.

- **Worlds.** `players()` and `entities(world)` read the checkpoint of the
  global track and of a world track at the barrier before and their frames up
  to the position, without the terrain. The adapter makes a scene of them
  (`RecordedContent.scene`). `WorldScenes` makes one scene per world and then
  looks in which of them a player is: an entity keeps its ID when it changes the
  world, so in one scene of all worlds the removal in the old world would take
  the player out of the new one.
- **States.** `state(subject)` and `container(world, block)` open the track
  they need. `StateTracks` reads the checkpoint at the barrier before the
  position and the frames up to it; its two subclasses only say what a
  question names, where a state begins and how it is decoded.
  `SubjectStates` starts at the presence the position lies in and lets the
  adapter decode the state (`RecordedContent.subject`).
  `ContainerStates` lets it find the latest frame of the block, by the
  position every container packet starts with, and load its data into a fresh
  block entity of its type (`RecordedContent.block`).

A state that was read stays in memory until a question needs another one;
asking again at the same moment costs no reading or decoding.

## API

### State of a player or an entity

```java
RecordedSubject subject = RecordedSubject.player(playerId);
ReplayMoment moment = replay.at(position);   // or session.scene().moment() in a playback

moment.state(subject).thenAccept(state -> state.ifPresent(found -> {
    found.aspect(SubjectState.EQUIPMENT).ifPresent(worn -> {
        ItemStack helmet = worn.items().get(EquipmentSlot.HEAD);
    });
    found.aspect(SubjectState.HOTBAR).ifPresent(hotbar ->
            hotbar.selected().ifPresent(slot -> { /* held slot 0-8 */ }));
    found.aspect(SubjectState.VITALS).ifPresent(vitals -> { /* health, food, saturation */ });
    found.aspect(SubjectState.EXPERIENCE).ifPresent(xp -> { /* level, progress, total */ });
}));
```

`SubjectState` is made of aspects. An aspect is one kind of state with one
value type, read with `aspect(...)`; a subject has the aspects that were
recorded for it:

| Aspect | Value | Subjects | Contents |
|---|---|---|---|
| `SubjectState.EQUIPMENT` | `Equipment` | players | worn and held items by `EquipmentSlot` |
| `SubjectState.HOTBAR` | `Section` | players | nine slots; `selected()` is the held slot |
| `SubjectState.INVENTORY` | `Section` | players | the main inventory |
| `SubjectState.CONTAINER` | `Section` | villagers, piglins, allays, minecarts, chest boats, chested animals | the items the subject carries |
| `SubjectState.VITALS` | `Vitals` | players | health, food and saturation |
| `SubjectState.EXPERIENCE` | `Experience` | players | level, progress and total |
| `SubjectState.EFFECTS` | `Effects` | players | active status effects; the server tells only the player about them, so they are sampled every tick |

The scene's entity effects come from the same `update_mob_effect`/`remove_mob_effect`
packets the server sends to the affected player or a vehicle's passengers. The
checkpoint writes the active effects; removals remain delta-only, so an early
removal survives a seek.

`sections()` lists the item sections the subject has, in order. The result
is empty when the subject is not part of the recording at the position.

An adapter adds an aspect with one class that reads it from the server when
recording and rebuilds it from its packets when playing back, and an entry
in the aspects of its version.

### Entities of the scene

```java
PlaybackScene scene = session.scene();   // entities and moment belong to one position
for (RecordedEntity entity : scene.entities()) {
    entity.location();          // world, x, y, z, yaw, pitch
    entity.health();            // when the scene shows it
    entity.flags();             // ON_FIRE, SNEAKING, GLIDING, ...
    entity.subject().ifPresent(subject -> scene.moment().state(subject));
}
```

`entities()` lists every entity of the viewed world as the viewer's client was
shown it; `entity(int)` resolves an entity ID that client knows. Both are
answered from the scene packets already played and need no I/O. Without a
viewer, `ReplayMoment.entities(world)` reads them from the recording.
`subject()` is present when the entity has a track of its own.

### Interactions

When a viewer right-clicks or attacks a replay entity, the playback bridge
reads the viewer's serverbound `interact` or `attack` packet before the
server's packet handler, consumes it, and publishes an event:

```java
framework.events().subscribe(plugin, event -> {
    if (event instanceof ReplayEventPublisher.PlaybackEntityInteracted clicked && !clicked.attack()) {
        // clicked.entity() is what the scene shows; schedule Bukkit work on the server thread
    }
});
```

Packets aimed at live entities pass unchanged. Replay Studio opens an
inventory view of the clicked subject this way.

### Containers

```java
moment.container(Key.key("minecraft:overworld"), new BlockPosition(12, 64, -30))
        .thenAccept(state -> state
                .flatMap(found -> found.aspect(SubjectState.CONTAINER))
                .ifPresent(chest -> { /* chest.items(): 27 slots, or 54 for a double chest */ }));
```

The result is a `SubjectState` with one `SubjectState.CONTAINER` section in
the container's own slot order: 3 slots for a furnace, 5 for a hopper or
brewing stand, 27 for a chest. It is empty when the recording has no
container at that block and position.

A viewer's right-click on a recorded container of the scene produces a
`PlaybackBlockInteracted` event with world, position and block entity type.
The playback bridge learns where containers are from the chunk and block update
packets it plays, and consumes the viewer's `use_item_on` packet for such a
block before the server's packet handler; clicks on other blocks pass.

```java
framework.events().subscribe(plugin, event -> {
    if (event instanceof ReplayEventPublisher.PlaybackBlockInteracted clicked) {
        // clicked.world(), clicked.position(), clicked.block(); query session.scene().moment().container(...)
    }
});
```
