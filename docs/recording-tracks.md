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

| Type | Keyed by | Role | Contents | Read during playback |
|---|---|---|---|---|
| `replay:global` | nothing | scene | world-wide packets: chat, tab list, player profiles, scoreboard and teams | always |
| `replay:world` | world | scene | the scene of one world: chunks, blocks, entities, effects, boss bars, time, weather, border | the viewed world always; other worlds when players there are queried |
| `replay:subject_state` | subject | state | the state of one subject that the scene does not show | when the subject's state is queried |
| `replay:block_state` | world | state | the contents of the containers of one world: chests, barrels, furnaces and more | when a container's contents are queried |

A recording has exactly one `replay:global` track, one `replay:world` track
per recorded world, one `replay:subject_state` track per recorded subject and
one `replay:block_state` track per world with containers. The global track
exists from the start; other tracks are created by their first frame or by a
checkpoint contribution with content.

The typed model keeps each type's metadata apart. `TrackSpec` is a sealed
interface with one record per type: `GlobalTrack` carries only its ID,
`WorldTrack` adds the world and its dimension, `BlockStateTrack` adds the
world, and `SubjectStateTrack` adds the subject metadata and its presence
intervals. `TrackKey` is the sealed key of the same four variants, and
`TrackTypeId` is the namespaced type in the manifest. Each type's runtime
implementation in `TrackTypeRegistry` owns its display name and its typed
checkpoint task; there is no universal optional-field descriptor, and no
code switches over a closed enum to decide what a track type is. A new track
type is a new sealed variant with its own key, task, target, checkpoint
contribution and playback service.

For example, a four-minute recording of two players who travelled from the
overworld into the nether, while a few chest minecarts and donkeys were in
view, consists of these tracks:

| ID | Type | Key | Segments | Size |
|---:|---|---|---:|---:|
| 0 | `replay:global` | | 8 | 32 KB |
| 1 | `replay:world` | `minecraft:overworld` | 8 | 28.5 MB |
| 2, 3 | `replay:subject_state` | the two players | 3 and 8 | 3 KB and 9 KB |
| 4 to 7, 10 | `replay:subject_state` | five chest minecarts | 1 each | under 1 KB each |
| 8, 9 | `replay:subject_state` | two donkeys with chests | 1 and 2 | under 1 KB each |
| 11 | `replay:world` | `minecraft:the_nether` | 7 | 11.9 MB |

Nearly all of the data is scene. A viewer in the nether reads tracks 0 and
11; the overworld's 28.5 MB stay untouched until the viewer switches to it.

## Typed capture targets

Every captured packet carries exactly one `CaptureTarget` in its
`CaptureContext`, set by the adapter. A target is a sealed variant, not a
mutable route that a later source can overwrite, so a packet can never claim
two tracks:

| Target | Track | Frame world |
|---|---|---|
| `SubjectState(subject)` | `replay:subject_state` track of that subject | none |
| `BlockState` | `replay:block_state` track of its world | its world |
| `GlobalScene` | `replay:global` track | none, applies in every world |
| `WorldScene` | `replay:world` track of its world | its world |
| `SubjectPresence(subject, present)` | presence event for that subject's track; carries no packet | none |

- A packet names a subject when its definition declares it as the
  recipient's own state (`RecipientState`), when it is a configured
  viewer-local payload that is kept as perspective data, or when Argus
  sampled it for an entity.
- A packet is block state when Argus read it from a container block; see
  [containers](#containers).
- A packet is global scene when its definition says it is world-wide, or
  when Argus reads a server value such as the tab list or the scoreboard.
  The scoreboard and teams never enter a subject state track.
- Every other packet belongs to the world it was observed in.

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
A `replay:subject_state` track holds only what no client sees without
opening the subject or being it.

Not recorded: the item a player holds on its cursor, its abilities, and the
contents of an ender chest. The contents of chests and other container
blocks are recorded per world, see [containers](#containers).

### State sources

A state track is filled by one of two sources. Both produce the native
packets the server sends a client that views the subject, so a state track
is packet-based like every other track.

- **Observed.** The server always sends a player its health, food and
  experience. The player's own `set_health` and `set_experience` describe
  their recipient and go to its state track.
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
removal for each block the recording knew in it, in the block state track,
and the chunk is read completely when it returns.

## Containers

Blocks hold items too: chests, barrels, shulker boxes, hoppers. Nobody
receives their contents without opening them, and a world can hold
thousands of them. They are therefore not subjects with a track each, but
share one `replay:block_state` track per world, in which every frame names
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
| `replay:world` | the scene of that world within the watch's coverage, including the boss bars with a player in the coverage |
| `replay:global` | the tab list, all online player profiles and the recorded scoreboard with its teams |
| `replay:subject_state` | the complete state of its subject, built like the packets a client receives on join or when opening the subject; an online player is included even when a world change leaves it outside every selected chunk |
| `replay:block_state` | the contents of every container of that world within the coverage |

The checkpoint planner turns the watch coverage and kept subjects into typed
`CheckpointTask` variants through `TrackTypeRegistry`: one global task, a
world task and a block-state task per covered world, and one subject task per
kept subject. The snapshotter returns a separate typed contribution per
`TrackKey` (`Scene`, `Subject` or `BlockState`). Empty contributions create
no track, while a non-empty contribution at the first barrier creates its
track just like a captured frame.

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
track it reads, or an empty one where the anchor stores none. Scene playback,
subject state queries, block state queries and other-world player lookups all
use the same barrier timeline.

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
| time | unsigned VarLong, nanoseconds since the previous frame of the segment or checkpoint |
| server tick | zigzag VarLong, ticks since the previous frame |
| sequence within the tick | VarInt |
| packet ID | VarInt |
| payload | the packet body |

Phase and world are properties of the track; every frame is a PLAY frame.
The first frame of a segment or checkpoint is relative to its start. A
frame header takes 6 to 10 bytes, and segments are compressed on top of
that.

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

The manifest names the adapter and registry the recording depends on, lists
the tracks, and lists every file with its type, size and SHA-256 digest:

```json
{
  "format": 2,
  "requiredFeatures": [],
  "optionalFeatures": [],
  "replayId": "0219de34-7e9f-47df-84e7-b85035cb7f43",
  "adapterId": "paper-<version>",
  "protocolVersion": 776,
  "registryFingerprint": "d0fc878c...",
  "payloadVersion": 1,
  "durationNanos": 235472855100,
  "barriers": [
    { "elapsedNanos": 0 },
    { "elapsedNanos": 30000000000 },
    { "elapsedNanos": 60000000000 }
  ],
  "tracks": [
    { "id": 0, "type": "replay:global" },
    { "id": 1, "type": "replay:world", "world": "minecraft:overworld",
      "dimension": { "type": "minecraft:overworld", "minY": -64, "height": 384 } },
    { "id": 8, "type": "replay:subject_state",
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

A `replay:subject_state` track stores its subject and its
[presence](#presence), in time order and without overlap. No other type has
one. A `replay:block_state` track stores the world whose containers it
holds. Manifest format 2 has no legacy `kind` field or `GLOBAL`/`WORLD`/
`STATE`/`BLOCK_STATE` values.

Track IDs are small integers assigned in order of creation. How the
manifest, the binary files and the adapter payload are versioned, and which
versions a framework reads, is described in
[format versioning](format-versioning.md).

## Playback

![Five tracks with checkpoints every 30 seconds. A viewer in the nether seeks to 1:45: the timeline reads checkpoint 3 and the following frames of the global and the nether track. The overworld track is read only for the player list, player A's state track only for a state query, and the donkey's state track is not read.](images/recording-tracks-playback.svg)

- **Opening.** Playback reads the index of every track and checks it against
  the manifest: the segments of its windows and the checkpoint files of its
  anchors must be exactly the files the manifest lists. Segments are read
  only when their frames are requested, through the shared segment cache.
- **Timeline.** `MergedTrackData` merges the global track and the viewed
  world's track into one stream. A seek starts at the floor barrier of the
  shared `BarrierTimeline` and reads the checkpoint of the same ordinal from
  each track's own anchors.
- **World switch.** `PlaybackSession.switchWorld(...)` lets the integration
  move the viewer, replaces the world track of the timeline and rebuilds the
  scene at the current position, like a seek. The viewer's world must have
  the build limits of the recorded dimension (see below).
- **Other worlds.** `PlaybackScene.players()` reads, for every
  world the viewer does not watch, that world's checkpoint at the floor
  barrier and its frames up to the current position. The adapter scans them
  for players and their positions (`SceneQueries.players(frames)`).
- **State.** `PlaybackSession.state(subject)` opens the subject's track on
  first use, reads its checkpoint at the floor barrier and its frames up to
  the current position, and lets the adapter decode them
  (`SubjectStateDecoder.decodeState`). `SubjectStateTracks` owns this path
  separately from block state playback.

- **Containers.** `PlaybackSession.container(world, position)` opens the
  world's block state track on first use and reads it like a state track.
  The adapter finds the latest frame of the position by the position every
  block state packet starts with, without decoding the others, and loads
  its data into a fresh block entity of its type
  (`BlockStateDecoder.decodeBlock`). `BlockStateTracks` owns this path and
  never consults subject presence.

State tracks and block state tracks keep the checkpoint of their last
barrier and the last decoded result; a query whose barrier and frames are
unchanged costs no reading or decoding.

Queries that may read a track outside the timeline return a
`CompletionStage`.

## API

### State of a player or an entity

```java
RecordedSubject subject = RecordedSubject.player(playerId);

session.scene().state(subject).thenAccept(state -> state.ifPresent(found -> {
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
is empty when the subject is not part of the recording at the current
position.

An adapter adds an aspect with one class that reads it from the server when
recording and rebuilds it from its packets when playing back, and an entry
in the aspects of its version.

### Entities of the scene

```java
PlaybackScene scene = session.scene();   // entities and states below belong to its position
for (RecordedEntity entity : scene.entities()) {
    entity.location();          // world, x, y, z, yaw, pitch
    entity.health();            // when the scene shows it
    entity.flags();             // ON_FIRE, SNEAKING, GLIDING, ...
    entity.subject().ifPresent(subject -> scene.state(subject));
}
```

`entities()` lists every entity of the viewed world at the current
position; `entity(int)` resolves an entity ID the viewer's client knows.
Both are answered from the scene packets already played and need no I/O.
`subject()` is present when the entity has a state track.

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
session.scene().container(Key.key("minecraft:overworld"), new BlockPosition(12, 64, -30))
        .thenAccept(state -> state
                .flatMap(found -> found.aspect(SubjectState.CONTAINER))
                .ifPresent(chest -> { /* chest.items(): 27 slots, or 54 for a double chest */ }));
```

The result is a `SubjectState` with one `SubjectState.CONTAINER` section in
the container's own slot order: 3 slots for a furnace, 5 for a hopper or
brewing stand, 27 for a chest. It is empty when the recording has no
container at the position at the current playback position.

A viewer's right-click on a recorded container of the scene produces a
`PlaybackBlockInteracted` event with world, position and block entity type.
The playback bridge learns where containers are from the chunk and block update
packets it plays, and consumes the viewer's `use_item_on` packet for such a
block before the server's packet handler; clicks on other blocks pass.

```java
framework.events().subscribe(plugin, event -> {
    if (event instanceof ReplayEventPublisher.PlaybackBlockInteracted clicked) {
        // clicked.world(), clicked.position(), clicked.block(); query session.container(...)
    }
});
```
