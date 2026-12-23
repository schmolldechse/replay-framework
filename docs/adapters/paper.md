# The Paper adapter

The adapter connects the framework to the protocol and the internals of one
Minecraft version. It implements the
[version contract](../virtual-observer.md#version-contract): packet
definitions, the native codecs, the Argus eye, world snapshots and the hooks
the shared Paper base in `paper-common` calls for capture, playback and
checkpoints (see [architecture](../architecture.md#shared-paper-base-and-version-modules)).
This document describes its boundaries and lists the policy of every packet.
Which versions exist, how one is chosen and how to add one is in the
[adapter index](README.md).

## One adapter per version

| Part | Where | Why |
|---|---|---|
| Packets | `paper-<version>`, package `nms.packet.clientbound.definition` | every adapter defines its packets itself: a table per domain, and a class for each packet that is read, changed or built |
| What the version names or shapes differently | `paper-<version>`, package `nms.release` | implements `AdapterVersion` and `MinecraftAccess` of `paper-nms`; the compiler asks for every method |
| Everything else | the module `paper-nms` | its sources are compiled again in every version module, against that version's Paper |

All adapters use the package `dev.voldechse.replayframework.adapter.paper.nms`
with the same class names. They never meet: each has a directory of its own
in the plugin jar and is loaded by a class loader of its own.

| Item | 26.2 | 26.3 |
|---|---|---|
| Built against | Paper `26.2.build.135-stable` | Paper `26.3.build.263-stable` |
| Protocol version | 776 | 777 |
| Adapter ID | `paper-26.2` | `paper-26.3` |
| Netty, as shipped with Paper | 4.2.15 | 4.2.16 |
| PLAY clientbound packets | 141 | 144 |
| Java | 26 | 26 |
| Payload version | 1 (plays 1) | 1 (plays 1) |

A definition knows its packet by name. The numeric ID is the running
server's: `NmsProtocolIntrospector` reads the live registries, and
`PaperPacketRegistry` refuses a server whose packets are not exactly the ones
in the adapter's tables, naming those that differ.

A replay names the packets behind its IDs, and they must be those of the server.
Capture and playback policy are not part of it, so a policy change never locks
out existing replays; playback always applies the current policy. When a replay
is playable is described in [format versioning](../format-versioning.md#compatibility-check).

### Entries the server does not have

A replay also names the entries of the registries that data packs can extend.
`RecordedRegistries` finds the server's entry for each recorded number, by name.
When the server has none, because a data pack is gone, the replay still opens
and shows:

| Missing | Shown |
|---|---|
| enchantment, armor trim, banner pattern, instrument, song | the item without it, also where a chat message shows one; a jukebox plays nothing |
| biome | plains |
| variant of an animal | the default variant |
| painting | `kebab`, which is one block in size and covers nothing |
| damage type | generic damage |

`missingEntries()` of `RecordedReplay` and `PlaybackSession` returns the names of
those the replay came across, and the server log has each once per opened replay.

## What 26.3 changed

| Area | 26.3 |
|---|---|
| Packet IDs | 104 clientbound PLAY packets have other IDs |
| New packets | clientbound `add_transient_block`, `post_effects` (PLAY and CONFIGURATION), `swing_animation` |
| Relative movement | `move_entity_pos` and `move_entity_pos_rot` carry a `VecDelta`, linear or a list of steps each relative to the previous one; the step count is packed into the ground-flag VarInt. The scene decoder uses the sum of all steps (`EntityMovement`). `move_entity_rot` writes the ground flag before the rotations |
| Position sync | `entity_position_sync` holds a `PositionPath` (one position or steps with tick offsets) and the rotations; it no longer carries a delta movement. The scene uses the end of the path |
| Arm swings | `animate` keeps wake-up and critical hits (renumbered 0 to 2); arm swings are `swing_animation` |
| Particles | `level_particles` has a maximum speed per axis and a randomization type; the particle is written first and the count as a VarInt |
| Explosion | `explode` has a `playSound` flag |
| Bit sets | `ByteBufCodecs.BIT_SET` writes a byte array instead of a long array (light masks) |
| Records | chunk with light, light update, remove entities, open book, open sign editor (`SignTextSlot`), update advancements (`PositionedAdvancement`), use item on and others are records with accessor names |
| Enum fallbacks | unknown IDs of chat completion actions, hands and sign sides decode to the first value instead of failing; a negative entity count in `remove_entities` fails |
| Level events | event 2001 (block broken by an entity, with sound) is `PARTICLES_AND_SOUND_DESTROY_BLOCK`; `PARTICLES_DESTROY_BLOCK` is 2014 (particles only). The block break actor effect sends 2001 |
| Player actions | `player_action` has the new action `CHANGE_DESTROY_DIRECTION`, which triggers nothing |
| Spawn info | the previous game type is an `Optional`, written as an optional VarInt |
| Snapshots | `ServerEntity` takes an `UpdateInterval` |

## Packages

`NmsReplayAdapter` is the entry point and `NmsAdapterProvider`
exposes it to adapter discovery.

| Package | Owns |
|---|---|
| `packet` | protocol discovery (`NmsProtocolIntrospector` reads the live registries into the shared `ProtocolSnapshot`; `NmsPacketRegistry` compares it through the shared `PaperPacketRegistry` with the adapter's tables), the native codec and every packet definition, in `packet.clientbound` |
| `argus` | the eye (`NmsArgusEye`), sampled values such as time, weather, boss bars and the player list (`NmsAmbientValues`), sampled entity state (`NmsSubjectStates`) and the platform queries Argus needs |
| `capture` | `NmsCaptureHooks`, the version half of the shared `PaperCaptureBridge`: live codec, definitions, connection identity, Paper's connection hook and `NmsServerReports`, which says what an event of the server hook means |
| `checkpoint` | `NmsSnapshotProvider` and `NativePacketCodec`, the version half of the shared `CheckpointAssembler`: snapshots of a coverage, the capture barrier that separates them from later frames, and their encoding |
| `playback` | rewriting, the viewer gate, injection, view reset, scene queries and interactions |

Definition naming and placement follow
[packet definition layout](../packet-definition-layout.md).

## Capture

```mermaid
flowchart LR
    subgraph serverthread["Server thread"]
        eye["NmsArgusEye<br/>Connection.send"]
        amb["NmsAmbientValues"]
        subj["NmsSubjectStates"]
        sends["Server hook<br/>PlayerList.broadcast, destroyBlockProgress"]
    end
    subgraph netty["Netty event loop, per player"]
        pe["ClientboundTap<br/>packet objects before encoding"]
    end
    eye --> defs["Clientbound definitions<br/>context, distribution, copies, state"]
    amb --> defs
    subj --> defs
    sends --> defs
    pe --> defs
    defs --> order["Capture order<br/>time, tick, sequence"]
    order --> core["Core capture route"]
```

- **Eyes** hand packet objects to Argus on the server thread before any
  encoding. Argus merges them and passes them through their clientbound
  definition to obtain their capture context.
- **Player connections** are observed by a `ClientboundTap` (shared, in
  `paper-common`) directly before the server's `packet_handler`, the tail of
  the pipeline. It sees every packet object before it is encoded and hands
  the packets of a bundle over one by one; the packet is encoded once, for
  the frame. Packets whose definition is not observable by eyes are
  tagged `PLAYER_ONLY`; packets that describe their recipient get the player
  as subject.
- **Server sends** reach `ServerHook` from the startup agent of
  `replay-adapter/server-hook`, which hooks `PlayerList.broadcast` and
  `ServerLevel.destroyBlockProgress`. `NmsCaptureHooks` names the native
  dimension, level and packet types; the shared bridge publishes each packet
  on the server thread as the one scene event (see
  [server sends](../virtual-observer.md#server-sends)).

Every path publishes through one capture-order allocator, so timestamps,
ticks, sequences and checkpoint barriers form one order.

## Checkpoints

A checkpoint covers the watch's current coverage. `PRELOAD_SCOPE` loads the
covered chunks first; `LOADED_ONLY` takes only chunks that are loaded. The
snapshot is taken on the server thread, and the capture barrier is allocated
only after it is ready. The core drains every frame ordered before the
barrier before it writes the checkpoint, so the snapshot and the following
frames never overlap.

Snapshot data is converted to native packets before it leaves the server
thread. The shared `CheckpointAssembler` in `paper-common` then orders them by
family (dimension, chunks, block entities, global state, entities and their
metadata), world and target, checks each against the registry and its
definition, and numbers the frames. The checkpoint of a `replay:subject_state` track is the complete state of
its subject, built from the same packets a client receives on join or when
opening the subject.

## Playback

```mermaid
flowchart TB
    subgraph outbound["Outbound to the viewer"]
        direction LR
        live["Live server packets"] --> gate["ViewerGate<br/>drops conflicting scene packets"]
        gate --> enc["Paper encoder"]
        frame["Replay frame"] --> rw["NmsReplayPacketRewriter<br/>definition policy, ID rewrite"]
        rw --> writer["ReplayChannelWriter<br/>written behind<br/>compression"]
        enc --> net["Compression, encryption, socket"]
        writer --> net
    end
    subgraph inbound["Inbound from the viewer"]
        direction LR
        useAttack["interact, attack"] --> inter["ReplayEntityInteractions<br/>before packet_handler"]
        inter -->|"aimed at a replay entity"| event["PlaybackEntityInteracted"]
        inter -->|"anything else"| server["Server"]
    end
```

| Class | Responsibility |
|---|---|
| `PaperPlaybackBridge` (shared) | the session's bridge: lifecycle, the frame pipeline (registry decision, scene, world filter, rewrite, write) and the shown scene; version parts come from `NmsPlaybackHooks` |
| `ViewerOutboundQueue` (shared) | runs frames and resets in order on the connection's event loop, at most 128 per turn, with one flush per turn and waiters for an idle queue |
| `NmsReplayPacketRewriter` | applies each definition's playback policy and rewrites entity IDs and UUIDs into a session-local identity space |
| `ReplayChannelWriter` (shared) | writes encoded replay packets from an anchor behind `compress` (or `prepender`), skipping the gate, the clientbound tap and the server's encoder, but keeping compression, framing and encryption |
| `ViewerGate` (shared) | suppresses live scene packets that would conflict with the replay; classifies the packet object by its definition, without encoding it; passes the viewer's own state and user interface |
| `NmsPlaybackHooks` | the version parts of a viewer: the codec that encodes for its connection, classification of live packets by type, rewriter, resetter, scene, interaction handler |
| `NmsPacketDecoder` | decodes recorded packets with the server's registries; one per adapter, shared by playback, `NmsRecordedContent` and `NmsPacketInspector`, without a player connection and without a lock |
| `NmsRecordedContent` | what recorded packets mean, with or without a viewer: the scene of a world through the shared `SceneModel`, subject state, containers and observer anchors |
| `NmsViewResetter` | removes replay-owned boss bars, tab entries, entities and block cracks on reset and close |
| `NmsSceneDecoder` | turns played frames into the changes of the shared `SceneModel`, which keeps type, position, name, health, equipment, effects and flags of every replay entity and the containers with recorded contents |
| `NmsStateAspects` | the aspects of the state of a subject (inventory, vitals, experience, container); each reads its state from the server when recording and rebuilds it from its packets in `SubjectState` when playing back |
| `NmsBlockStateDecoder` | builds a container's contents from the block state track |
| `ReplayEntityInteractions` | consumes `interact` and `attack` packets aimed at replay entities and `use_item_on` packets aimed at recorded containers |

Replay packets are never recaptured, because they enter the pipeline head-side
of the clientbound tap.

A live `respawn` lifts the gate's isolation, so the viewer's client receives
the new world's live chunks after a world change. Isolation resumes with the
next view rebuild.

Seek reconstruction emits only packets marked checkpoint-relevant. Sounds,
particles, animations and other transient packets are sent during normal
playback at their recorded time but are not replayed as a burst after a
seek.

## Compatibility and limits

An adapter serves its Minecraft version and all its hotfixes, see
[hotfixes](README.md#hotfixes). Custom server software, modified built-in
registries or protocol translators can invalidate assumptions even when the
nominal game version matches.

Only semantics the adapter models explicitly are transformed. Opaque or
unknown values are never guessed from field shape, packet names or payload
bytes.

## Quality assurance

The tests in `paper-nms` run in every version module, against that version's
Paper: the same expectations hold for every adapter's own packets. A version
module keeps only the tests of what the version does differently. They cover
the packet tables against the live registry, every packet class, the native
codec, capture ordering, checkpoints, rewriting, view reset, the scene, the
subject state and entity interactions.

## Argus measurements

### 26.3

Paper 26.3 build 263, no player online (logins refused during the
measurement), measured 2026-11-27.

| Check | Result |
|---|---|
| Chunks at view distance 6 | 213 `level_chunk_with_light` within 100 ticks, all distinct, no client acknowledgement needed |
| Spawned cow | `add_entity`, metadata, `entity_position_sync`, motion, attributes, then movement |
| `Bukkit.getOnlinePlayers()`, `World.getPlayers()`, level players, player count | all 0 |
| One watch with several eyes | 240 x 240 region, 9 eyes: each of 517 chunks and 205 entities published once |
| Two overlapping watches | each has a complete scene; closing one leaves the other untouched (no chunk lost, no forget or remove) |
| 30 wandering animals over 62 seconds, replayed like a client | 979 relative steps, all as stepped `VecDelta`, 119 absolute checks, no step for an unknown entity. 80 checks differ by less than 0.01 blocks; the largest difference, 0.78 blocks, is the movement of one send interval: the server sends movement every 3 ticks, and an `entity_position_sync` takes the place of a relative step for that interval (here a fall of 0.77 blocks). No difference accumulates |
| 400 x 400 region | lattice of 25 eyes loaded 1077 chunks without duplicates |
| Storm started | rain start and rain level packets from the sampled source |
| After closing an eye | no further packets |

### 26.2

Paper 26.2 build 135, no player online unless noted.

| Check | Result |
|---|---|
| Chunks at view distance 6 | 213 `level_chunk_with_light` within 100 ticks, no client acknowledgement needed |
| Spawned cow | `add_entity`, metadata, attributes, then continuous movement |
| `Bukkit.getOnlinePlayers()`, `World.getPlayers()`, level players, player count | all 0 |
| One watch with several eyes | each chunk and entity published once |
| Two overlapping watches | each has a complete scene; closing one leaves the other untouched |
| 30 wandering animals over 62 seconds, replayed like a client | 1800 relative steps, 148 absolute checks, largest difference 0.27 blocks, no step for an unknown entity |
| 400 x 400 region | lattice loaded 1077 chunks without duplicates |
| Storm started | rain start and rain level packets from the sampled source |
| After closing an eye | no further packets |

## Protocol inventory

### STATUS, LOGIN and CONFIGURATION

Packets of these phases set up or manage a connection. None of them is
recorded or ever injected into an established PLAY connection:

- **STATUS:** `status_response`, `pong_response`.
- **LOGIN:** `login_disconnect`, `hello`, `login_finished`,
  `login_compression`, `custom_query`, `cookie_request`.
- **CONFIGURATION:** `cookie_request`, `custom_payload`, `disconnect`,
  `finish_configuration`, `keep_alive`, `ping`, `reset_chat`,
  `registry_data`, `resource_pack_pop`, `resource_pack_push`,
  `store_cookie`, `transfer`, `update_enabled_features`, `update_tags`,
  `select_known_packs`, `custom_report_details`, `server_links`,
  `clear_dialog`, `show_dialog`, `code_of_conduct` and, since 26.3,
  `post_effects`.

### PLAY clientbound

Every PLAY clientbound packet has exactly one definition in the tables of an
adapter. A packet in both versions is treated the same way in both.

| Column | Values |
|---|---|
| Category | `stateful`: restores state; `ephemeral`: an event at one moment; `configurable`: recorded according to the `CapturePolicy`; `control`: connection management |
| Playback | `replayed`; `replayed, IDs rewritten` into the session's identity space; `viewer-local`: never applied to the viewer's client; `blocked`: rejected |
| Checkpoint | whether checkpoints contain it and seeks rebuild it |
| Source | `eye, broadcast` and `eye, membership`: from the eyes, see [merging](../virtual-observer.md#one-scene-from-many-eyes); `view-local`: one view's own state, never recorded; `ears`: from player connections with the [recipient-copy](../capture-source-policy.md#recipient-copies) declaration, `world-wide` into the global track; `own state`: the recipient's state track |

A `-` source means the definition's capture disposition is `DISCARD`: no frame is written even when a player receives the packet. Only `set_health` and `set_experience` use `own state`; player inventories and selected slots are sampled by Argus.

| Packet | Domain | Category | Playback | Checkpoint | Source | Notes |
|---|---|---|---|---|---|---|
| `minecraft:add_entity` | entity | stateful | replayed, IDs rewritten | yes | eye, membership |  |
| `minecraft:add_transient_block` | world | ephemeral | replayed | no | eye, broadcast | new in 26.3: a falling block that cannot place itself shows its state briefly |
| `minecraft:animate` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:award_stats` | player | stateful | viewer-local | no | - |  |
| `minecraft:block_changed_ack` | world | control | blocked | no | - |  |
| `minecraft:block_destruction` | effect | ephemeral | replayed, IDs rewritten | no | server sends | the hook is the only source |
| `minecraft:block_entity_data` | world | stateful | replayed | yes | eye, broadcast | with complete data also the contents of containers, read by Argus into the block state track |
| `minecraft:block_event` | world | ephemeral | replayed | no | server sends | the hook is the only source |
| `minecraft:block_update` | world | stateful | replayed | no | eye, broadcast |  |
| `minecraft:boss_event` | effect | stateful | replayed, IDs rewritten | yes | from Argus, copies dropped |  |
| `minecraft:bundle_delimiter` | connection | control | blocked | no | - | a bundle boundary; never injected into an established connection |
| `minecraft:change_difficulty` | world | stateful | viewer-local | no | - |  |
| `minecraft:chunk_batch_finished` | connection | control | blocked | no | - |  |
| `minecraft:chunk_batch_start` | connection | control | blocked | no | - |  |
| `minecraft:chunks_biomes` | world | stateful | replayed | no | eye, broadcast |  |
| `minecraft:clear_dialog` | ui | stateful | viewer-local | no | - |  |
| `minecraft:clear_titles` | ui | stateful | viewer-local | no | - |  |
| `minecraft:command_suggestions` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:commands` | ui | stateful | viewer-local | no | - |  |
| `minecraft:container_close` | ui | stateful | viewer-local | no | - |  |
| `minecraft:container_set_content` | ui | stateful | viewer-local | no | - | the inventory is read every tick by Argus |
| `minecraft:container_set_data` | ui | stateful | viewer-local | no | - |  |
| `minecraft:container_set_slot` | ui | stateful | viewer-local | no | - | the inventory is read every tick by Argus |
| `minecraft:cookie_request` | connection | control | blocked | no | - |  |
| `minecraft:cooldown` | ui | stateful | viewer-local | no | - |  |
| `minecraft:custom_chat_completions` | chat | stateful | viewer-local | no | - |  |
| `minecraft:custom_payload` | connection | configurable | replayed | no | not recorded, private view | plugin channel messages belong to the plugin and its client |
| `minecraft:custom_report_details` | connection | control | blocked | no | - |  |
| `minecraft:damage_event` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:debug/block_value` | diagnostic | control | blocked | no | - |  |
| `minecraft:debug/chunk_value` | diagnostic | control | blocked | no | - |  |
| `minecraft:debug/entity_value` | diagnostic | control | blocked | no | - |  |
| `minecraft:debug/event` | diagnostic | control | blocked | no | - |  |
| `minecraft:debug_sample` | diagnostic | control | blocked | no | - |  |
| `minecraft:delete_chat` | chat | ephemeral | viewer-local | no | - |  |
| `minecraft:disconnect` | connection | control | blocked | no | - |  |
| `minecraft:disguised_chat` | chat | configurable | replayed | no | ears, copies to all players, world-wide | public chat only; `includeChat` and `chatFilter` apply |
| `minecraft:entity_event` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:entity_position_sync` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:explode` | effect | ephemeral | replayed, IDs rewritten | no | server sends |  |
| `minecraft:forget_level_chunk` | world | stateful | replayed | no | eye, membership |  |
| `minecraft:game_event` | world | stateful | replayed | yes | ears, from Argus, copies dropped | only the weather is replayed; it is an ambient value that Argus samples |
| `minecraft:game_rule_values` | world | stateful | viewer-local | no | - |  |
| `minecraft:game_test_highlight_pos` | diagnostic | control | blocked | no | - |  |
| `minecraft:hurt_animation` | effect | ephemeral | viewer-local, discarded | no | - |  |
| `minecraft:initialize_border` | world | stateful | replayed | yes | ears, from Argus, copies dropped | delta after the initialize_border checkpoint |
| `minecraft:keep_alive` | connection | control | blocked | no | - |  |
| `minecraft:level_chunk_with_light` | world | stateful | replayed | yes | eye, membership |  |
| `minecraft:level_event` | world | ephemeral | replayed | no | server sends | the hook is the only source, also of what every player hears |
| `minecraft:level_particles` | effect | ephemeral | replayed, IDs rewritten | no | server sends |  |
| `minecraft:light_update` | world | stateful | replayed | no | eye, broadcast |  |
| `minecraft:login` | connection | control | blocked | no | - |  |
| `minecraft:low_disk_space_warning` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:map_item_data` | world | stateful | replayed, IDs rewritten | yes | from Argus, copies dropped |  |
| `minecraft:merchant_offers` | ui | stateful | viewer-local | no | - |  |
| `minecraft:mount_screen_open` | ui | stateful | viewer-local | no | - |  |
| `minecraft:move_entity_pos_rot` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast | a relative step; seeks replay it |
| `minecraft:move_entity_pos` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast | a relative step; seeks replay it |
| `minecraft:move_entity_rot` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast | a relative step; seeks replay it |
| `minecraft:move_minecart_along_track` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:move_vehicle` | entity | ephemeral | viewer-local | no | - |  |
| `minecraft:open_book` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:open_screen` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:open_sign_editor` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:ping` | connection | control | blocked | no | - |  |
| `minecraft:place_ghost_recipe` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:player_abilities` | player | stateful | viewer-local | no | - |  |
| `minecraft:player_chat` | chat | configurable | replayed | no | ears, copies to all players, world-wide | replayed as `disguised_chat`; whispers, team and group messages are not recorded |
| `minecraft:player_combat_end` | player | ephemeral | viewer-local | no | - |  |
| `minecraft:player_combat_enter` | player | ephemeral | viewer-local | no | - |  |
| `minecraft:player_combat_kill` | player | ephemeral | viewer-local | no | - |  |
| `minecraft:player_info_remove` | player | stateful | replayed, IDs rewritten | no | from Argus, copies dropped, world-wide | tab list |
| `minecraft:player_info_update` | player | stateful | replayed, IDs rewritten | yes | from Argus, copies dropped, world-wide | tab list and player profiles |
| `minecraft:player_look_at` | player | ephemeral | viewer-local | no | - |  |
| `minecraft:player_position` | player | stateful | viewer-local | no | - |  |
| `minecraft:player_rotation` | player | stateful | viewer-local | no | - |  |
| `minecraft:pong_response` | connection | control | blocked | no | - |  |
| `minecraft:post_effects` | player | stateful | viewer-local | no | - | new in 26.3: the player's own screen post effects, sent only to that player |
| `minecraft:projectile_power` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| `minecraft:recipe_book_add` | ui | stateful | viewer-local | no | - |  |
| `minecraft:recipe_book_remove` | ui | stateful | viewer-local | no | - |  |
| `minecraft:recipe_book_settings` | ui | stateful | viewer-local | no | - |  |
| `minecraft:remove_entities` | entity | stateful | replayed, IDs rewritten | no | eye, membership |  |
| `minecraft:remove_mob_effect` | effect | stateful | replayed, IDs rewritten | no | server sends | the hook reports the end of an effect; a player's also in its state track |
| `minecraft:reset_score` | scoreboard | stateful | replayed, IDs rewritten | no | from Argus, copies dropped |  |
| `minecraft:resource_pack_pop` | connection | control | blocked | no | - |  |
| `minecraft:resource_pack_push` | connection | control | blocked | no | - |  |
| `minecraft:respawn` | player | stateful | viewer-local | no | - |  |
| `minecraft:rotate_head` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:section_blocks_update` | world | stateful | replayed | no | eye, broadcast |  |
| `minecraft:select_advancements_tab` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:server_data` | ui | stateful | viewer-local | no | - |  |
| `minecraft:server_links` | ui | stateful | viewer-local | no | - |  |
| `minecraft:set_action_bar_text` | ui | ephemeral | viewer-local | no | - |  |
| `minecraft:set_border_center` | world | stateful | replayed | no | ears, from Argus, copies dropped | delta after the initialize_border checkpoint |
| `minecraft:set_border_lerp_size` | world | stateful | replayed | no | ears, from Argus, copies dropped | delta after the initialize_border checkpoint |
| `minecraft:set_border_size` | world | stateful | replayed | no | ears, from Argus, copies dropped | delta after the initialize_border checkpoint |
| `minecraft:set_border_warning_delay` | world | stateful | replayed | no | ears, from Argus, copies dropped | delta after the initialize_border checkpoint |
| `minecraft:set_border_warning_distance` | world | stateful | replayed | no | ears, from Argus, copies dropped | delta after the initialize_border checkpoint |
| `minecraft:set_camera` | player | stateful | viewer-local | no | - |  |
| `minecraft:set_chunk_cache_center` | world | stateful | viewer-local | no | view-local |  |
| `minecraft:set_chunk_cache_radius` | world | stateful | viewer-local | no | view-local |  |
| `minecraft:set_cursor_item` | ui | stateful | viewer-local | no | - |  |
| `minecraft:set_default_spawn_position` | world | stateful | replayed | yes | ears, from Argus, copies dropped | delta after the initialize_border checkpoint |
| `minecraft:set_display_objective` | scoreboard | stateful | replayed, IDs rewritten | yes | from Argus, copies dropped |  |
| `minecraft:set_entity_data` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| `minecraft:set_entity_link` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| `minecraft:set_entity_motion` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:set_equipment` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| `minecraft:set_experience` | player | stateful | viewer-local | no | own state |  |
| `minecraft:set_health` | player | stateful | viewer-local | no | own state |  |
| `minecraft:set_held_slot` | player | stateful | viewer-local | no | - | the selected slot is read every tick by Argus |
| `minecraft:set_objective` | scoreboard | stateful | replayed, IDs rewritten | yes | from Argus, copies dropped |  |
| `minecraft:set_passengers` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| `minecraft:set_player_inventory` | ui | stateful | viewer-local | no | - | the inventory is read every tick by Argus |
| `minecraft:set_player_team` | scoreboard | stateful | replayed, IDs rewritten | yes | from Argus, copies dropped |  |
| `minecraft:set_score` | scoreboard | stateful | replayed, IDs rewritten | yes | from Argus, copies dropped |  |
| `minecraft:set_simulation_distance` | world | stateful | replayed | yes | view-local |  |
| `minecraft:set_subtitle_text` | ui | stateful | viewer-local | no | - |  |
| `minecraft:set_time` | world | stateful | replayed | yes | ears, from Argus, copies dropped | sampled by Argus |
| `minecraft:set_title_text` | ui | stateful | viewer-local | no | - |  |
| `minecraft:set_titles_animation` | ui | stateful | viewer-local | no | - |  |
| `minecraft:show_dialog` | ui | stateful | viewer-local | no | - |  |
| `minecraft:sound_entity` | effect | ephemeral | replayed, IDs rewritten | no | server sends | the hook is the only source |
| `minecraft:sound` | effect | ephemeral | replayed | no | server sends | the hook is the only source |
| `minecraft:start_configuration` | connection | control | blocked | no | - |  |
| `minecraft:stop_sound` | effect | ephemeral | replayed | no | not recorded, private view |  |
| `minecraft:store_cookie` | connection | control | blocked | no | - |  |
| `minecraft:swing_animation` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast | new in 26.3: arm swings, which left `animate` |
| `minecraft:system_chat` | chat | configurable | replayed | no | ears, copies to all players, world-wide | only what every online player received; the action bar is not recorded |
| `minecraft:tab_list` | ui | stateful | viewer-local | no | - |  |
| `minecraft:tag_query` | diagnostic | control | blocked | no | - |  |
| `minecraft:take_item_entity` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:teleport_entity` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| `minecraft:test_instance_block_status` | diagnostic | control | blocked | no | - |  |
| `minecraft:ticking_state` | connection | stateful | replayed | yes | ears, from Argus, copies dropped | sampled by Argus |
| `minecraft:ticking_step` | connection | control | blocked | no | - |  |
| `minecraft:transfer` | connection | control | blocked | no | - |  |
| `minecraft:update_advancements` | player | stateful | viewer-local | no | - |  |
| `minecraft:update_attributes` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| `minecraft:update_mob_effect` | effect | stateful | replayed, IDs rewritten | yes | server sends | the hook reports each change; read when an entity appears; a player's also in its state track |
| `minecraft:update_recipes` | ui | stateful | viewer-local | no | - |  |
| `minecraft:update_tags` | world | stateful | viewer-local | no | - |  |
| `minecraft:waypoint` | ui | stateful | viewer-local | no | - |  |
