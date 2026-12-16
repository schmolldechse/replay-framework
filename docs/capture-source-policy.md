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

A recording takes every packet from exactly one of three sources, recorded as
the packet's `CaptureOrigin`:

1. **Argus eyes (`OBSERVER`).** The scene, meaning chunks, blocks, block
   entities and every tracked entity including players, comes from the
   virtual observers of the recording (see
   [virtual observers](virtual-observer.md)). An eye receives exactly what a
   neutral player at its position would receive, independent of the players
   that happen to be connected.
2. **Player connections (`PLAYER_ONLY`).** Packets the server sends only to
   listed players, such as sounds, particles, level events, explosions, chat
   and the tab list, are captured from the connections of real players. The
   server sends one packet object to all recipients, so copies of different
   recipients are merged.
3. **The server's sends.** The server hands sounds, level events and
   block-breaking progress to listed players only, and not to the player who
   caused them. An agent adds hooks to the methods that send them, so a
   recording receives each one with or without a player in range (see
   below).

Serverbound packets are never recorded or read: whatever they change reaches
the recording through an eye.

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
entity's trackers. The adapter therefore hooks all three methods.
`replay-adapter/server-hook` is a Java agent that inserts one call to
`ServerHook` at the start of each. The server is started with it (see
[virtual observers](virtual-observer.md#server-sends)) and the capture bridge
listens. The bridge publishes each event once, with the dimension and
position it comes from; from the trackers it takes entity sounds only.

**Which plugin sounds are recorded.** A call on a world or the server that
names a position or an emitting entity says that something sounds there, and
is recorded. A call that addresses listeners is not: `player.playSound(...)`,
audiences, `/playsound`, and an Adventure sound without a position or with
`Emitter.self()`, which follows each listener. A private "kill confirmed"
sound looks the same at the connection as the sound of a broken block, so the
hook is the only source of these events and a copy a player's connection
receives never becomes scene data. The definitions of these packets declare
`RecipientCopies.sentByServer()`: sounds, entity sounds, block events,
block-breaking progress and local level events. A global level event does not
pass the hook; the server sends it to each player separately, and it is
recorded from the connections like any other player-only event. A packet is
published only when its definition declares it and no eye delivers it.

Particles and explosions do not pass these methods; the server builds them
per player. They are recorded from the connections of players in range only.
Case 017 covers them.

A server without the agent, or one whose methods the agent could not hook,
does not run the framework, so a recording never lacks these events.

## Thread boundary

The clientbound tap executes on a Netty event-loop thread. It must not read
mutable Bukkit, Paper, CraftBukkit, or NMS world state.

Clientbound packets are seen as objects by a channel handler at the tail of
each player connection's pipeline, before the server encodes them. The tap
never changes, drops or delays a packet. A definition reads the object
directly, and the packet is encoded once, for the frame.

Eyes, sampled world state and the hook of the server run on the server thread, the hook also on any thread a plugin sends from.
Cross-thread publication uses the adapter's capture-order allocator so
timestamps, server ticks, sequence numbers, checkpoint barriers, and
recording-scope filtering retain one ordering contract.

## Recipient copies

The server sends a player-only event, such as a sound or an explosion, to
every player in range. A recording observes it once per recipient and must
keep one event. Eye packets need no such step: the server hands the same
object to every eye, and Argus merges by object identity and reference
counts.

Every definition of a packet recorded from player connections declares how
its copies are recognized (`RecipientCopies`). There is no default; the
catalog rejects a definition without a declaration, because only the
packet's server code tells which kind applies. The examples name packets by
identifier; which kind a packet has is decided per adapter and listed in its
[adapter document](adapters/README.md):

| Kind | Meaning | Examples |
|---|---|---|
| `identicalPayload` | equal bytes for every recipient, often one packet object; a copy at any connection is the event | particles, boss bar, tab list |
| `keyedBy` | built per recipient with recipient-specific fields; the identity holds only the fields that describe the event | explosion without knockback, global level event without its projected position, mob effect without its remaining duration |
| `sentByServer` | the server hands the packet to a path the hook watches; the hook is the only source, and copies at connections are dropped as private | sounds, block events, block-breaking progress, local level events |
| `deliveredToAllPlayers` | chat is public only when every online player received it; then it is one event | player chat, disguised chat, system chat |
| `deliveredByScene` | the scene supplies the packet itself; copies from players are dropped | time and weather, sampled by Argus |
| `unique` | every observation is an event of its own | |

A copy at a connection does not tell whether the server meant it for everyone
or for that player only. The kinds therefore name where the scene event comes
from instead of inferring it from who received a copy.

The adapter attaches the identity to the packet as a `RecipientCopy`. Each
recording merges copies itself, after deciding whether the packet belongs
to it, so a copy outside a region never hides the copy inside it. Of all
copies of an event a recording keeps as many as a single recipient
received. Because each connection writes its copy on its own thread, a copy
can be captured one tick later; an event therefore stays open for the tick
it was first seen in and the next one.

Known limit: two equal events in adjacent ticks that reached disjoint
recipients are merged into one. Sounds carry a random seed and most events a
position, so this practically affects only repeated identical particles.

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

Mob-effect packets are sent only to the affected player or a vehicle's
passengers, so they are captured from those connections and keyed by entity
and effect. Hurt animation is personal feedback for the hit player and is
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
The core then writes it to that player's state track instead of the scene;
see [recording tracks](recording-tracks.md#subjects). Copies of other
players are irrelevant here, because each player receives only its own
state. A configured viewer-local payload is also kept as perspective data in
the recipient's state track; it is never part of the scene and never replayed.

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
chest of a llama, has no packet to capture either and is sampled too; see
[subject state](virtual-observer.md#subject-state).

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
