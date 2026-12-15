# Paper 26.2 adapter

The Paper 26.2 adapter implements the [version contract](../virtual-observer.md#version-contract)
for Minecraft 26.2. It owns everything that depends on the protocol: packet
definitions, the native codecs, the Argus eye, world snapshots and the hooks
the shared Paper base in `paper-common` calls for capture, playback and
checkpoints (see [architecture](../architecture.md#shared-paper-base-and-version-modules)).
This document describes its boundaries and lists the policy of every packet.

## Runtime baseline

| Item | Value |
|---|---|
| Server | Paper `26.2.build.135-stable` |
| Java | 26 |
| Netty | 4.2.15, as shipped with Paper |
| Protocol version | 776 |
| Adapter ID | `paper-26.2` |
| Payload version | 1 (plays 1) |

Version-bound NMS access stays inside
`dev.voldechse.replayframework.adapter.paper.v26_2`.

The registry fingerprint is derived at runtime from the live protocol
registry: phase, direction, ID, type name and codec of every packet. Capture
and playback policy are not part of it, so a policy change never locks out
existing replays; playback always applies the current policy. A replay is
playable when its adapter ID and protocol version match, its payload
version lies in the range the adapter plays and the fingerprint matches;
see [format versioning](../format-versioning.md).

## Packages

`Paper26_2ReplayAdapter` is the entry point and `Paper26_2AdapterProvider`
exposes it to adapter discovery.

| Package | Owns |
|---|---|
| `packet` | protocol discovery (`Paper26_2ProtocolIntrospector` reads the live registries into the shared `ProtocolSnapshot`; `Paper26_2PacketRegistry` validates it with the shared `PaperPacketRegistry` against the 26.2 catalog), the native codec and every packet definition, in `packet.clientbound` |
| `argus` | the eye (`Paper26_2ArgusEye`), sampled ambient values such as time and weather (`Paper26_2AmbientValues`), sampled entity state (`Paper26_2SubjectStates`) and the platform queries Argus needs |
| `capture` | `Paper26_2CaptureHooks`, the version half of the shared `PaperCaptureBridge`: live codec, definitions, connection identity, Paper's connection hook and the native packets the server hook delivers |
| `checkpoint` | `Paper26_2SnapshotProvider` and `Paper26_2NativePacketCodec`, the version half of the shared `CheckpointAssembler`: snapshots of a coverage, the capture barrier that separates them from later frames, and their encoding |
| `playback` | rewriting, the viewer gate, injection, view reset, scene queries and interactions |

Definition naming and placement follow
[packet definition layout](../packet-definition-layout.md).

## Capture

```mermaid
flowchart LR
    subgraph serverthread["Server thread"]
        eye["Paper26_2ArgusEye<br/>Connection.send"]
        amb["Paper26_2AmbientValues"]
        subj["Paper26_2SubjectStates"]
        sends["Server hook<br/>PlayerList.broadcast, destroyBlockProgress"]
    end
    subgraph netty["Netty event loop, per player"]
        pe["ClientboundTap<br/>packet objects before encoding"]
    end
    eye --> defs["Clientbound definitions<br/>context, distribution, delivery, state"]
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
- **Server sends** reach `ServerHook` from the agent of
  `replay-adapter/server-hook`, which hooks `PlayerList.broadcast` and
  `ServerLevel.destroyBlockProgress`. `Paper26_2CaptureHooks` names the native
  dimension, level and packet types; the shared bridge publishes each packet
  through the delivery aggregator as `SERVER_SENDS` authority; pending player
  copies of the same event are replaced by one public scene packet (see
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
definition, and numbers the frames. The checkpoint of a `STATE` track is the complete state of
its subject, built from the same packets a client receives on join or when
opening the subject.

## Playback

```mermaid
flowchart TB
    subgraph outbound["Outbound to the viewer"]
        direction LR
        live["Live server packets"] --> gate["ViewerGate<br/>drops conflicting scene packets"]
        gate --> enc["Paper encoder"]
        frame["Replay frame"] --> rw["Paper26_2ReplayPacketRewriter<br/>definition policy, ID rewrite"]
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
| `PaperPlaybackBridge` (shared) | the session's bridge: lifecycle, the frame pipeline (registry decision, scene, world filter, rewrite, write) and the queries; version parts come from `Paper26_2PlaybackHooks` |
| `ViewerOutboundQueue` (shared) | runs frames and resets in order on the connection's event loop, at most 128 per turn, with one flush per turn and waiters for an idle queue |
| `Paper26_2ReplayPacketRewriter` | applies each definition's playback policy and rewrites entity IDs and UUIDs into a session-local identity space |
| `ReplayChannelWriter` (shared) | writes encoded replay packets from an anchor behind `compress` (or `prepender`), skipping the gate, the clientbound tap and the server's encoder, but keeping compression, framing and encryption |
| `ViewerGate` (shared) | suppresses live scene packets that would conflict with the replay; classifies the packet object by its definition, without encoding it; passes the viewer's own state and user interface |
| `Paper26_2PlaybackHooks` | the 26.2 parts of a viewer: live codec, classification of live packets by type, rewriter, resetter, scene, interaction handler |
| `Paper26_2ViewerScene` | the shared `SceneModel` with the 26.2 scene decoder, the state decoders and the observer anchors of a viewer |
| `Paper26_2ViewResetter` | removes replay-owned boss bars, tab entries, entities and block cracks on reset and close |
| `Paper26_2SceneDecoder` | turns played frames into the changes of the shared `SceneModel`, which keeps type, position, name, health, equipment, effects and flags of every replay entity and the containers with recorded contents |
| `Paper26_2StateAspects` | the aspects of the state of a subject (inventory, vitals, experience, container); each reads its state from the server when recording and rebuilds it from its packets in `SubjectState` when playing back |
| `Paper26_2BlockStateDecoder` | builds a container's contents from the block state track |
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

The adapter requires the pinned Paper protocol and compatible registries.
Custom server software, modified registries, datapacks or protocol
translators can invalidate assumptions even when the nominal game version
matches.

Only semantics the adapter models explicitly are transformed. Opaque or
unknown values are never guessed from field shape, packet names or payload
bytes. The registry fingerprint is a compatibility guard, not a substitute
for validating custom runtime content.

## Quality assurance

Every clientbound definition has a test against the live registry. Further tests cover the native codec, capture ordering, Argus
platform behavior, checkpoints, rewriting, the outbound
gate, view reset, the scene entity tracker, the subject state decoder and
entity interactions. Tests run against the pinned Paper development bundle,
so IDs, codecs and native types match the version used for compilation.

## Argus measurements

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
  `clear_dialog`, `show_dialog`, `code_of_conduct`.

### PLAY clientbound

Every PLAY clientbound packet has exactly one definition. The table is
generated from the definitions' declarations.

| Column | Values |
|---|---|
| Category | `stateful`: restores state; `ephemeral`: an event at one moment; `configurable`: recorded according to the `CapturePolicy`; `control`: connection management |
| Playback | `replayed`; `replayed, IDs rewritten` into the session's identity space; `viewer-local`: never applied to the viewer's client; `blocked`: rejected |
| Checkpoint | whether checkpoints contain it and seeks rebuild it |
| Source | `eye, broadcast` and `eye, membership`: from the eyes, see [merging](../virtual-observer.md#one-scene-from-many-eyes); `view-local`: one view's own state, never recorded; `scene only`: player copies are dropped and Argus supplies the packet; `ears`: from player connections with the [packet-delivery](../capture-source-policy.md#packet-delivery) declaration, `world-wide` into the global track; `own state`: the recipient's state track |

A `-` source means the definition's capture disposition is `DISCARD`: no frame is written even when a player receives the packet. Only `set_health` and `set_experience` use `own state`; player inventories and selected slots are sampled by Argus.

| ID | Packet | Domain | Category | Playback | Checkpoint | Source | Notes |
|---:|---|---|---|---|---|---|---|
| 0 | `minecraft:bundle_delimiter` | connection | control | blocked | no | - | a bundle boundary; never injected into an established connection |
| 1 | `minecraft:add_entity` | entity | stateful | replayed, IDs rewritten | yes | eye, membership |  |
| 2 | `minecraft:animate` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| 3 | `minecraft:award_stats` | player | stateful | viewer-local | no | - |  |
| 4 | `minecraft:block_changed_ack` | world | control | blocked | no | - |  |
| 5 | `minecraft:block_destruction` | effect | ephemeral | replayed, IDs rewritten | no | ears, identical copies | public scene only with server-hook authority; otherwise private by CapturePolicy |
| 6 | `minecraft:block_entity_data` | world | stateful | replayed | yes | eye, broadcast | with complete data also the contents of containers, read by Argus into the block state track |
| 7 | `minecraft:block_event` | world | ephemeral | replayed | no | ears, identical copies | public scene only with server-hook authority; otherwise private by CapturePolicy |
| 8 | `minecraft:block_update` | world | stateful | replayed | no | eye, broadcast |  |
| 9 | `minecraft:boss_event` | effect | stateful | replayed, IDs rewritten | yes | eyes and players, per-world reference counted |  |
| 10 | `minecraft:change_difficulty` | world | stateful | viewer-local | no | - |  |
| 11 | `minecraft:chunk_batch_finished` | connection | control | blocked | no | - |  |
| 12 | `minecraft:chunk_batch_start` | connection | control | blocked | no | - |  |
| 13 | `minecraft:chunks_biomes` | world | stateful | replayed | no | eye, broadcast |  |
| 14 | `minecraft:clear_titles` | ui | configurable | replayed | no | ears, identical copies, world-wide | public announcement only with opt-in and full online coverage; replayed unchanged |
| 15 | `minecraft:command_suggestions` | ui | ephemeral | viewer-local | no | - |  |
| 16 | `minecraft:commands` | ui | stateful | viewer-local | no | - |  |
| 17 | `minecraft:container_close` | ui | stateful | viewer-local | no | - |  |
| 18 | `minecraft:container_set_content` | ui | stateful | viewer-local | no | - | the inventory is read every tick by Argus |
| 19 | `minecraft:container_set_data` | ui | stateful | viewer-local | no | - |  |
| 20 | `minecraft:container_set_slot` | ui | stateful | viewer-local | no | - | the inventory is read every tick by Argus |
| 21 | `minecraft:cookie_request` | connection | control | blocked | no | - |  |
| 22 | `minecraft:cooldown` | ui | stateful | viewer-local | no | - |  |
| 23 | `minecraft:custom_chat_completions` | chat | stateful | viewer-local | no | - |  |
| 24 | `minecraft:custom_payload` | connection | configurable | viewer-local | no | - |  |
| 25 | `minecraft:damage_event` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| 26 | `minecraft:debug/block_value` | diagnostic | control | blocked | no | - |  |
| 27 | `minecraft:debug/chunk_value` | diagnostic | control | blocked | no | - |  |
| 28 | `minecraft:debug/entity_value` | diagnostic | control | blocked | no | - |  |
| 29 | `minecraft:debug/event` | diagnostic | control | blocked | no | - |  |
| 30 | `minecraft:debug_sample` | diagnostic | control | blocked | no | - |  |
| 31 | `minecraft:delete_chat` | chat | ephemeral | viewer-local | no | - |  |
| 32 | `minecraft:disconnect` | connection | control | blocked | no | - |  |
| 33 | `minecraft:disguised_chat` | chat | ephemeral | replayed | no | ears, identical copies, world-wide | public only when not a vanilla private type and delivered to all online or intrinsically public; private chat is never scene |
| 34 | `minecraft:entity_event` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| 35 | `minecraft:entity_position_sync` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| 36 | `minecraft:explode` | effect | ephemeral | replayed, IDs rewritten | no | ears, keyed copies | inherently public world effect |
| 37 | `minecraft:forget_level_chunk` | world | stateful | replayed | no | eye, membership |  |
| 38 | `minecraft:game_event` | world | stateful | replayed | yes | scene only, from Argus | only the weather is replayed; it is an ambient value that Argus samples |
| 39 | `minecraft:game_rule_values` | world | stateful | viewer-local | no | - |  |
| 40 | `minecraft:game_test_highlight_pos` | diagnostic | control | blocked | no | - |  |
| 41 | `minecraft:mount_screen_open` | ui | stateful | viewer-local | no | - |  |
| 42 | `minecraft:hurt_animation` | effect | ephemeral | viewer-local, discarded | no | - |  |
| 43 | `minecraft:initialize_border` | world | stateful | replayed | yes | scene only, from Argus | delta after the initialize_border checkpoint |
| 44 | `minecraft:keep_alive` | connection | control | blocked | no | - |  |
| 45 | `minecraft:level_chunk_with_light` | world | stateful | replayed | yes | eye, membership |  |
| 46 | `minecraft:level_event` | world | ephemeral | replayed | no | ears, keyed copies | global event inherently public; local event needs server-hook authority |
| 47 | `minecraft:level_particles` | effect | ephemeral | replayed, IDs rewritten | no | ears, identical copies | public scene with at least two recipients; otherwise private by CapturePolicy |
| 48 | `minecraft:light_update` | world | stateful | replayed | no | eye, broadcast |  |
| 49 | `minecraft:login` | connection | control | blocked | no | - |  |
| 50 | `minecraft:low_disk_space_warning` | ui | ephemeral | viewer-local | no | - |  |
| 51 | `minecraft:map_item_data` | world | stateful | viewer-local | no | - |  |
| 52 | `minecraft:merchant_offers` | ui | stateful | viewer-local | no | - |  |
| 53 | `minecraft:move_entity_pos` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast | a relative step; seeks replay it |
| 54 | `minecraft:move_entity_pos_rot` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast | a relative step; seeks replay it |
| 55 | `minecraft:move_minecart_along_track` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| 56 | `minecraft:move_entity_rot` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast | a relative step; seeks replay it |
| 57 | `minecraft:move_vehicle` | entity | ephemeral | viewer-local | no | - |  |
| 58 | `minecraft:open_book` | ui | ephemeral | viewer-local | no | - |  |
| 59 | `minecraft:open_screen` | ui | ephemeral | viewer-local | no | - |  |
| 60 | `minecraft:open_sign_editor` | ui | ephemeral | viewer-local | no | - |  |
| 61 | `minecraft:ping` | connection | control | blocked | no | - |  |
| 62 | `minecraft:pong_response` | connection | control | blocked | no | - |  |
| 63 | `minecraft:place_ghost_recipe` | ui | ephemeral | viewer-local | no | - |  |
| 64 | `minecraft:player_abilities` | player | stateful | viewer-local | no | - |  |
| 65 | `minecraft:player_chat` | chat | configurable | replayed | no | ears, keyed copies, world-wide | replayed as `disguised_chat`; public only on full coverage (or intrinsic broadcast); vanilla private types never public; private chat never scene |
| 66 | `minecraft:player_combat_end` | player | ephemeral | viewer-local | no | - |  |
| 67 | `minecraft:player_combat_enter` | player | ephemeral | viewer-local | no | - |  |
| 68 | `minecraft:player_combat_kill` | player | ephemeral | viewer-local | no | - |  |
| 69 | `minecraft:player_info_remove` | player | stateful | replayed, IDs rewritten | no | ears, identical copies, world-wide | tab list; shared state merged per recipient |
| 70 | `minecraft:player_info_update` | player | stateful | replayed, IDs rewritten | yes | ears, identical copies, world-wide | tab list and player profiles; shared state merged per recipient |
| 71 | `minecraft:player_look_at` | player | ephemeral | viewer-local | no | - |  |
| 72 | `minecraft:player_position` | player | stateful | viewer-local | no | - |  |
| 73 | `minecraft:player_rotation` | player | stateful | viewer-local | no | - |  |
| 74 | `minecraft:recipe_book_add` | ui | stateful | viewer-local | no | - |  |
| 75 | `minecraft:recipe_book_remove` | ui | stateful | viewer-local | no | - |  |
| 76 | `minecraft:recipe_book_settings` | ui | stateful | viewer-local | no | - |  |
| 77 | `minecraft:remove_entities` | entity | stateful | replayed, IDs rewritten | no | eye, membership |  |
| 78 | `minecraft:remove_mob_effect` | effect | stateful | replayed, IDs rewritten | no | players and passengers, keyed copies | shared state merged across recipients |
| 79 | `minecraft:reset_score` | scoreboard | stateful | viewer-local | no | - |  |
| 80 | `minecraft:resource_pack_pop` | connection | control | blocked | no | - |  |
| 81 | `minecraft:resource_pack_push` | connection | control | blocked | no | - |  |
| 82 | `minecraft:respawn` | player | stateful | viewer-local | no | - |  |
| 83 | `minecraft:rotate_head` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| 84 | `minecraft:section_blocks_update` | world | stateful | replayed | no | eye, broadcast |  |
| 85 | `minecraft:select_advancements_tab` | ui | ephemeral | viewer-local | no | - |  |
| 86 | `minecraft:server_data` | ui | stateful | viewer-local | no | - |  |
| 87 | `minecraft:set_action_bar_text` | ui | configurable | replayed | no | ears, identical copies, world-wide | public announcement only with opt-in and full online coverage; replayed unchanged |
| 88 | `minecraft:set_border_center` | world | stateful | replayed | no | scene only, from Argus | delta after the initialize_border checkpoint |
| 89 | `minecraft:set_border_lerp_size` | world | stateful | replayed | no | scene only, from Argus | delta after the initialize_border checkpoint |
| 90 | `minecraft:set_border_size` | world | stateful | replayed | no | scene only, from Argus | delta after the initialize_border checkpoint |
| 91 | `minecraft:set_border_warning_delay` | world | stateful | replayed | no | scene only, from Argus | delta after the initialize_border checkpoint |
| 92 | `minecraft:set_border_warning_distance` | world | stateful | replayed | no | scene only, from Argus | delta after the initialize_border checkpoint |
| 93 | `minecraft:set_camera` | player | stateful | viewer-local | no | - |  |
| 94 | `minecraft:set_chunk_cache_center` | world | stateful | viewer-local | no | view-local |  |
| 95 | `minecraft:set_chunk_cache_radius` | world | stateful | viewer-local | no | view-local |  |
| 96 | `minecraft:set_cursor_item` | ui | stateful | viewer-local | no | - |  |
| 97 | `minecraft:set_default_spawn_position` | world | stateful | replayed | yes | scene only, from Argus | delta after the initialize_border checkpoint |
| 98 | `minecraft:set_display_objective` | scoreboard | stateful | viewer-local | no | - |  |
| 99 | `minecraft:set_entity_data` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| 100 | `minecraft:set_entity_link` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| 101 | `minecraft:set_entity_motion` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| 102 | `minecraft:set_equipment` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| 103 | `minecraft:set_experience` | player | stateful | viewer-local | no | own state |  |
| 104 | `minecraft:set_health` | player | stateful | viewer-local | no | own state |  |
| 105 | `minecraft:set_held_slot` | player | stateful | viewer-local | no | - | the selected slot is read every tick by Argus |
| 106 | `minecraft:set_objective` | scoreboard | stateful | viewer-local | no | - |  |
| 107 | `minecraft:set_passengers` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| 108 | `minecraft:set_player_inventory` | ui | stateful | viewer-local | no | - | the inventory is read every tick by Argus |
| 109 | `minecraft:set_player_team` | scoreboard | stateful | viewer-local | no | - |  |
| 110 | `minecraft:set_score` | scoreboard | stateful | viewer-local | no | - |  |
| 111 | `minecraft:set_simulation_distance` | world | stateful | replayed | yes | view-local |  |
| 112 | `minecraft:set_subtitle_text` | ui | configurable | replayed | no | ears, identical copies, world-wide | public announcement only with opt-in and full online coverage; replayed unchanged |
| 113 | `minecraft:set_time` | world | stateful | replayed | yes | scene only, from Argus | sampled by Argus |
| 114 | `minecraft:set_title_text` | ui | configurable | replayed | no | ears, identical copies, world-wide | public announcement only with opt-in and full online coverage; replayed unchanged |
| 115 | `minecraft:set_titles_animation` | ui | configurable | replayed | no | ears, identical copies, world-wide | public announcement only with opt-in and full online coverage; replayed unchanged |
| 116 | `minecraft:sound_entity` | effect | ephemeral | replayed, IDs rewritten | no | ears, identical copies | public scene only with server-hook authority; otherwise private by CapturePolicy |
| 117 | `minecraft:sound` | effect | ephemeral | replayed | no | ears, identical copies | public scene only with server-hook authority; otherwise private by CapturePolicy |
| 118 | `minecraft:start_configuration` | connection | control | blocked | no | - |  |
| 119 | `minecraft:stop_sound` | effect | ephemeral | replayed | no | ears, identical copies | recipient effect; private by CapturePolicy |
| 120 | `minecraft:store_cookie` | connection | control | blocked | no | - |  |
| 121 | `minecraft:system_chat` | chat | configurable | replayed | no | ears, identical copies, world-wide | vanilla broadcasts or full online coverage; overlays and private types never public |
| 122 | `minecraft:tab_list` | ui | stateful | viewer-local | no | - |  |
| 123 | `minecraft:tag_query` | diagnostic | control | blocked | no | - |  |
| 124 | `minecraft:take_item_entity` | effect | ephemeral | replayed, IDs rewritten | no | eye, broadcast |  |
| 125 | `minecraft:teleport_entity` | entity | stateful | replayed, IDs rewritten | no | eye, broadcast |  |
| 126 | `minecraft:test_instance_block_status` | diagnostic | control | blocked | no | - |  |
| 127 | `minecraft:ticking_state` | connection | control | blocked | no | - |  |
| 128 | `minecraft:ticking_step` | connection | control | blocked | no | - |  |
| 129 | `minecraft:transfer` | connection | control | blocked | no | - |  |
| 130 | `minecraft:update_advancements` | player | stateful | viewer-local | no | - |  |
| 131 | `minecraft:update_attributes` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| 132 | `minecraft:update_mob_effect` | effect | stateful | replayed, IDs rewritten | yes | players and passengers, keyed copies | shared state merged across recipients |
| 133 | `minecraft:update_recipes` | ui | stateful | viewer-local | no | - |  |
| 134 | `minecraft:update_tags` | world | stateful | viewer-local | no | - |  |
| 135 | `minecraft:projectile_power` | entity | stateful | replayed, IDs rewritten | yes | eye, broadcast |  |
| 136 | `minecraft:custom_report_details` | connection | control | blocked | no | - |  |
| 137 | `minecraft:server_links` | ui | stateful | viewer-local | no | - |  |
| 138 | `minecraft:waypoint` | ui | stateful | viewer-local | no | - |  |
| 139 | `minecraft:clear_dialog` | ui | stateful | viewer-local | no | - |  |
| 140 | `minecraft:show_dialog` | ui | stateful | viewer-local | no | - |  |
