# Capture source policy

## Purpose

Replay capture must describe server state independently of an arbitrary packet
recipient. The preferred source is therefore the Minecraft protocol itself:
clientbound packets the server sends, captured as the server built them.
Paper or Bukkit events are not a capture source.

This policy applies to every Paper adapter. It is intentionally independent of
a specific Minecraft packet registry. Each adapter documents the concrete
packet names and encodings that implement the policy for its version.

## Source precedence

A recording takes every packet from exactly one of three sources, and only
through the watch that covers it:

1. **Argus eyes.** The scene, meaning chunks, blocks, block
   entities and every tracked entity including players, comes from the
   virtual observers of the recording (see
   [virtual observers](virtual-observer.md)). An eye receives exactly what a
   neutral player at its position would receive, independent of the players
   that happen to be connected.
2. **Player connections.** Only two things are taken from the connections of
   real players: the recipient's own state and public chat.
3. **The server's sends.** The server hands sounds, level events and
   block-breaking progress to listed players only, and not to the player who
   caused them. An agent adds hooks to the methods that send them, so a
   recording receives each one with or without a player in range (see
   below).

Serverbound packets are never recorded or read: whatever they change reaches
the recording through an eye.

Everything captured names one `TrackTarget`, the [track](recording-tracks.md#capture-events)
it belongs to: `Global`, `Terrain`, `World`, `Subject` or `Container`. Argus
publishes through four typed sinks (`GlobalSceneSink`, `WorldSceneSink`,
`SubjectStateSink`, `BlockStateSink`), so a source cannot write another
type's track. In particular the scoreboard, teams and player list are global
values and never enter a subject track.

Packets a player's connection receives that an eye receives as well, such as
chunks or entity movement, are not published: the scene comes from the eyes
only. Neither are packets that describe one player's own view, such as its
chunk cache center or its own position correction.

Every clientbound definition declares one `CaptureDisposition`:

| Disposition | Meaning |
|---|---|
| `SCENE` | Scene data from an eye or a player connection. |
| `RECIPIENT_STATE` | The state of the player whose connection received it, such as health or experience. |
| `CONFIGURABLE` | Kept only when the recording's `CapturePolicy` allows it. |
| `DISCARD` | Connection-control, unsupported or viewer-local data that never becomes recording data. |

A disposition is a rule about **network traffic**: it says what capture takes
from an eye, a player connection or a send of the server, and it is applied
there. The registry carries it as `capturedFromTraffic`. It is not a rule
about what a recording may store. State an adapter reads itself, such as a
player's inventory, is recorded as packets of types no traffic source takes.
The core rejects only control and unsupported packets, whatever built them. `set_health` and `set_experience` are
the only recipient-state packets in the current adapters; player inventories
and selected slots are sampled from the server instead.

## The server's sends

The server sends the sound of a step, of a block that is placed, broken or
used, and the progress of a block being broken through
`PlayerList.broadcast` and `ServerLevel.destroyBlockProgress`. Both walk the
listed players and skip the player who caused the event, because that
player's client plays it itself. An unlisted eye never receives them, and
with nobody else in range no connection does.

The Bukkit `World#playSound(Entity, ...)` takes a third way and sends to the
entity's trackers. The adapter therefore hooks all three methods. The hook
also names every change of the state a recording keeps in containers, see
[state changes](#state-changes-from-the-server).
`replay-adapter/server-hook` is a Java agent that inserts one call to
`ServerHook` at the start of each. The server is started with it (see
[virtual observers](virtual-observer.md#server-sends)) and the capture bridge
listens. The bridge publishes each event once, with the dimension and
position it comes from; from the trackers it takes entity sounds only.

Paper sends the sounds of a wither, a dragon, an end portal and a raid to each
player on its own, at a place it moves towards that player. The hook takes them
where they happen. While the game rule `global_sound_events` is on, the first
three belong to every recording; the horn belongs to those that cover the middle
of the raid. A client hears the horn from sixteen blocks away at most, so the
playback places it near the viewer, as the server does for a player.

**Which plugin sounds are recorded.** A call on a world or the server that
names a position or an emitting entity says that something sounds there, and
is recorded. A call that addresses listeners is not: `player.playSound(...)`,
audiences, `/playsound`, and an Adventure sound without a position or with
`Emitter.self()`, which follows each listener. A private "kill confirmed"
sound looks the same at the connection as the sound of a broken block, so the
hook is the only source of these events and a copy a player's connection
receives never becomes scene data. The definitions of these packets declare
`RecipientCopies.sentByServer()`: sounds, entity sounds, block events,
block-breaking progress, level events, particles and explosions. The hook
takes particles only when they are addressed to everyone in the world and
an explosion without any player's knockback. A packet is published only
when its definition declares it and no eye delivers it.

A server without the agent, or one whose methods the agent could not hook,
does not run the framework, so a recording never lacks these events.

## State changes from the server

The state of containers and of entity inventories has no packet a
connection receives. Argus does not ask for it at an interval: the server
hook names the places where the server changes it, and Argus reads the
changed block, entity or inventory in the next tick.

- A block entity marks itself changed (`Level.blockEntityChanged`), which
  covers hoppers, furnaces, brewing stands, dispensers, droppers, the
  Bukkit API and commands, and a block is set (`LevelChunk.setBlockState`),
  which covers placing, breaking, double chests and bookshelves.
- A decorated pot sets its item (`DecoratedPotBlockEntity.setTheItem`),
  which it does without marking itself changed.
- An inventory of an entity changes: `SimpleContainer.setChanged` and
  `removeItemNoUpdate` for villagers and horses, the item methods of
  `ContainerEntity` for minecarts and boats, and `setChanged` of
  `AbstractMinecartContainer` and `AbstractChestBoat`.
- Data is loaded into an entity (`Entity.load`), as `/data merge entity` does.

The effects of an entity need no reading: `LivingEntity.onEffectAdded`,
`onEffectUpdated` and `onEffectsRemoved` say what changed, and that is recorded
as the packet the player gets. They are read once when an entity appears and
after its data was loaded.

An `ItemStack` that a plugin changes in place after
`Inventory#getItem` (`setAmount`), and a tool that writes chunk sections
directly, do not tell the server anything changed. Such a change reaches the
recording with the next change of the same container and with the next
checkpoint, which reads every container completely.

## Thread boundary

The clientbound tap executes on a Netty event-loop thread. It must not read
mutable Bukkit, Paper, CraftBukkit, or NMS world state.

Clientbound packets are seen as objects by a channel handler at the tail of
each player connection's pipeline, before the server encodes them. The tap
never changes, drops or delays a packet. A definition reads the object
directly, and the packet is encoded once, for the frame.

Eyes, sampled world state and the reading of changed state run on the server thread; the hook of the server also runs on any thread a plugin sends from.
Cross-thread publication uses the adapter's capture-order allocator so
timestamps, server ticks, sequence numbers, checkpoint barriers, and
recording-scope filtering retain one ordering contract.

## Recipient copies

A player-only packet at a player connection never tells whether the server
meant it for everyone or for that player. Every definition of such a packet
therefore declares where the scene gets the event from
(`RecipientCopies`). There is no default; the catalog rejects a definition
without a declaration. Which kind a packet has is listed in the
[adapter documents](adapters/README.md):

| Kind | Meaning | Examples |
|---|---|---|
| `sentByServer` | the hook watches the method that sends it or makes the change; copies at connections are dropped | sounds, particles, explosions, level events, block events, block-breaking progress, status effects |
| `deliveredByScene` | Argus reads the value; copies are dropped | time and weather, boss bars, the tab list, teams, the sidebar, the list and below-name objectives and maps, sampled by Argus |
| `deliveredToAllPlayers` | chat is public only when every online player received it; then it is one event | player chat, disguised chat, system chat |
| `privateView` | the server only sends it to selected players; it is not recorded | `stop_sound` |

A definition may also suppress an observation that must not become part of
the scene at all, such as the action bar of one player in a system message.

### Chat

The protocol has no flag that tells a message for everyone from one a plugin
sent to a group, such as staff or party chat, and plugins use the standard
chat type for both. A chat message is therefore public only when every online
player received it. The bridge counts the copies of one event over the same
two-tick window and records the message once, when the last online player's
copy arrives. Whispers and team messages reach their two sides as different
packets, because the chat type is part of the identity, so they never
complete.

The set of online players follows the join and quit events of the server,
which come before the join and the quit message. With fewer than two players
online, nothing counts as public chat: a message to the only player online
reaches everyone online, and the protocol cannot show it was meant for that
player. The chat policy of a recording (`includeChat`, `chatFilter`) applies
to every message that is public.

A plugin that sends the same text to every online player one by one, for
example a message for staff while only staff are online, looks like a
broadcast and is recorded.

Titles and action bars are viewer-local and are not recorded.

Boss bars need one more step. The server sends `add` and `remove` only to the
affected player and updates to every player of the bar. Capture therefore
folds them into a per-world active set with reference-counted recipients: an
add is kept as a full state, an update only while the bar is active in the
recipient's world, and a remove only when it removes the last recipient in
that world. The checkpoint writes a full add for every bar active in that
world. If the last recipient disconnects without a remove packet, capture
publishes a synthetic remove at the close before dropping the recipient;
linear playback and a seek after the disconnect therefore agree on the bar's
absence.

Hurt animation is personal feedback for the hit player and is
discarded instead of becoming scene state.

A message the server sends as player chat to some recipients and as
disguised chat to recipients that hide the sender is recorded once per form,
each when its own recipients cover all online players.

## Recipient state

Some packets a player receives describe that player rather than the scene,
such as its health and experience. They are not part of the scene and are
never replayed into the viewer's own HUD, but they are a source of that
player's state.

Every definition declares whether its packet describes its recipient
(`RecipientState`):

| Declaration | Meaning | Examples |
|---|---|---|
| `none` | the packet does not describe its recipient | default |
| `always` | every copy describes the recipient | `set_health`, `set_experience` |
| `when(...)` | only copies that match a condition do | none so far |

A packet that describes its recipient names the recipient as its subject.
The core then writes it to that player's typed `SubjectState` target instead
of the scene;
see [recording tracks](recording-tracks.md#subjects). Copies of other
players are irrelevant here, because each player receives only its own
state. A configured viewer-local payload is also kept as perspective data in
the recipient's track; it is never part of the scene and never replayed.

Such a packet carries no position of its own. In a recording with a region,
capture therefore places it at the recipient's latest player anchor, which
Argus samples for every online player on each server tick. The anchor is at
most one tick old. A recipient outside the scope is not recorded; a world-wide
scope does not need the position. This rule applies to every recipient-state
packet, not only to `set_health` and `set_experience`.

A player's inventory and selected slot are not declared. The server does
not send a player every change of them: in creative mode the client sets
its slots itself, and while a container is open the inventory is updated
through that container's window. Argus therefore reads both every tick.
The state of entities nobody receives without opening them, such as the
chest of a llama, and of blocks such as chests has no packet to capture
either. The server hook tells Argus when the server changes it, and Argus
reads it then; see [subject state](virtual-observer.md#subject-state).

## Adapter responsibilities

Packet-driven capture is divided into small version-bound responsibilities:

- the capture bridge owns the connection handlers, capture ordering, and
  failure propagation;
- the clientbound definitions own context, distribution and playback policy
  of their packet;
- the server hook hands the packets the server sends around a position or
  from an entity to the bridge;
- the Argus platform owns the eye, sampled world state and player queries; and
- the playback rewriter owns session-local entity and UUID references.

Replay injection is not an event fallback. The version bridge first encodes a
rebuilt native packet with the live Paper codec, then writes the packet ID and
body from an anchor handler behind the connection's compression. Replay
traffic therefore never reaches the clientbound tap and is not recaptured. The
live outbound gate remains a
channel handler whose sole responsibility is suppressing conflicting live
scene packets for that viewer.

The version-neutral core does not depend on Paper, CraftBukkit, NMS, or
Netty types. A new adapter may use different native packet classes, but
it must preserve these responsibility and thread boundaries.

## Validation requirements

Each adapter must test its own packet layouts and source decisions: every
clientbound definition against the live registry, the distribution and
scene membership of observable packets, and entity-reference rewriting. The
server hook has its own tests for the inserted call.

Generic tests continue to cover ordering, checkpoint boundaries, scope
routing, merging of eyes, buffering, seek reconstruction, and neutral-observer
contracts. An adapter test must not be replaced by a generic test when the
asserted packet layout differs between Minecraft versions.
