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
   listed players, such as sounds, particles, level events, explosions, chat,
   titles and the tab list, are captured from the connections of real players.
   The server sends one packet object to all recipients, so copies of different
   recipients are collected by the shared delivery aggregator before a
   recording decides what they mean.
3. **The server's sends around a position (`SERVER_SENDS`).** The server hands
   sounds, local level events, block events and block-breaking progress to
   listed players only, and not to the player who caused them. An agent adds
   a hook to the methods that send them, so a recording receives each one with
   or without a player in range (see below).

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
| `CONFIGURABLE` | Kept only when the recording's `CapturePolicy` allows it, such as chat and titles. |
| `DISCARD` | Connection-control, unsupported or viewer-local data that never becomes recording data. |

The registry derives the structural capture flag from this disposition, the
capture bridge routes by it, and the core rejects control and unsupported
packets even if an adapter sends them. `set_health` and `set_experience` are
the only recipient-state packets in the current adapters; player inventories
and selected slots are sampled from the server instead.

## The server's sends around a position

The server sends the sound of a step, of a block that is placed, broken or
used, and the progress of a block being broken through
`PlayerList.broadcast` and `ServerLevel.destroyBlockProgress`. Both walk the
listed players and skip the player who caused the event, because that
player's client plays it itself. An unlisted eye never receives them, and
with nobody else in range no connection does.

The adapter therefore hooks both methods. `replay-adapter/server-hook` is a
Java agent that inserts one call to `ServerHook` at the start of each. The
plugin loads it into the running server (see
[virtual observers](virtual-observer.md#server-sends)) and listens. The hook
takes the dimension, level, packet and raw arguments, including block-breaking
progress `-1`. The hook is the **authority** for the event: the bridge
publishes it as one public scene packet with `CaptureOrigin.SERVER_SENDS`.

Player copies of a `SERVER_AUTHORITY` event are held in the delivery window
(see [packet delivery](#packet-delivery)). If the hook reports the same event,
the pending ear copies are discarded and the hook's packet is the single scene
frame. If the hook does not report it before the window closes, the ear copies
are only private perspective effects of their recipients, kept or dropped by
the recording's `CapturePolicy`. A late ear copy inside the hook's
confirmation window is dropped; after that window, the same packet is a new
event. This makes public effects possible without players in range while never
turning an unresolvable private effect into scene data. The hook runs on the
server thread while a connection tap sees the copy only when that connection's
event loop writes it, which can lag several ticks behind a chunk burst; the
confirmation is therefore retained for five ticks.

The hook is not rewritten or removed by this policy; hook startup, per-version
targets and lifecycle are tracked separately in case 045.

Particles and explosions do not pass these two methods; the server builds
them per player. They are recorded from the connections of players in range
only, with the world-effect audience rules below.

If the agent cannot be loaded, for example because the server's Java forbids
loading agents, capture warns once. Player connections still capture what
they receive; unconfirmed `SERVER_AUTHORITY` copies follow the private-effect
route instead of entering the scene.

## Packet delivery

Every definition of a packet recorded from player connections declares a
`PacketDelivery`: the event identity shared by its recipient copies and its
`CaptureAudience`. There is no default; the catalog rejects a definition
without a declaration, because only the packet's server code tells which
interaction applies. The audience decides whether a copy can become public
scene data, shared state, or only a private perspective for its recipient:

| Audience | Meaning | Examples |
|---|---|---|
| `SERVER_AUTHORITY` | Public scene only when the server-sends hook confirms the event. Ear copies are buffered for the ordering window; without confirmation they take the private-effect route. | sounds, entity sounds, block events, block destruction, local level events |
| `EAR_WORLD_INHERENT` | Inherently public world effect captured from recipient copies without a hook. | explosions, global level events |
| `EAR_WORLD_MULTI_RECIPIENT` | World effect that becomes public scene data only when at least two distinct recipients received it; a single recipient's copy is private. | particles |
| `RECIPIENT_EFFECT` | One recipient's private perspective effect; always follows the private-effect route. | stop sound |
| `CHAT` | Chat whose publicity follows recipient coverage and the recording's chat policy. | player chat, disguised chat, system chat |
| `ANNOUNCEMENT` | Public title or action-bar announcement, recorded only with the opt-in policy and full online coverage. | title text, subtitle, title animation, clear titles, action bar |
| `SHARED_STATE` | Shared world state sent to several recipients and merged into one scene event. | boss bars, tab list, mob effects |
| `DELIVERED_BY_SCENE` | The scene supplies the packet itself, usually because Argus samples the ambient value; player copies are dropped. | weather, time, borders, spawn |

The delivery declaration also names the copy identity:

| Identity kind | Meaning | Examples |
|---|---|---|
| `identicalPayload` | equal bytes for every recipient, often one packet object | sounds, particles, block events, local level events, boss bar, tab list, chat, titles |
| `keyedBy` | built per recipient with recipient-specific fields; the identity holds only the fields that describe the event | explosion without knockback, global level event without its projected position, player chat without its recipient index, mob effect without its remaining duration |
| `unique` | every observation is an event of its own | a definition that has no shared event |
| `deliveredByScene` | the scene supplies the packet itself; copies from players are dropped | time and weather, sampled by Argus |

### Ordering window and delivery matching

Copies of one event are sent in one server tick, but each recipient connection
writes its copy on its own thread; the server hook runs on the server thread.
An unconfirmed event therefore stays open for the tick it was first seen in
and the next one. The shared `DeliveryAggregator` buffers those copies until
the window closes, so the hook always has a chance to confirm a
`SERVER_AUTHORITY` event even when an ear copy arrives first. Once confirmed,
the hook remains authoritative for that event identity for five ticks so a
copy still queued on a busy connection event loop cannot become a second,
private frame. A checkpoint barrier flushes all pending events before it is
allocated, so a deferred event can never move across the checkpoint that was
taken after it.

The aggregator is shared by all recordings and never filters by a recording's
scope. It attaches `CaptureDelivery` facts to every emitted packet. Each
recording resolves its own scope, participants and `CapturePolicy` first;
only then does its `DeliveryMatcher` merge scene delivery copies. A copy
outside a recording's scope therefore never hides a copy inside it. Of all
copies of one scene event a recording keeps as many as a single recipient
received: when one player received an event twice, it happened twice; when two
players received it once each, it happened once. Recipient state tracks are
never matched; every recipient keeps its own perspective.

Because the window spans two server ticks, two equal events in adjacent ticks
that reached disjoint recipients are merged. Equal events include a random
seed or a position for almost every kind of event, so this is a known and
accepted limit.

### Chat

Chat definitions declare `CaptureAudience.CHAT` with protocol-only facts:
kind (`PLAYER`, `DISGUISED`, `SYSTEM`), sender, bound chat type key, private
vanilla type flag and whether it is an intrinsically public vanilla system
broadcast. The aggregator adds recipient coverage from the online roster.

For every recording, `CapturePolicy.includeChat(...)` and `chatFilter(...)`
apply first. Then `chatVisibility(Predicate<ChatContext>)` decides whether the
message is public scene content; returning `false` routes it through
`privateChat(...)`. The default predicate treats a message as public only when
it is not an explicitly private vanilla type and either an intrinsically public
vanilla broadcast (death, join, quit, advancement) or delivered to all online
players. A channel message a plugin sends to a staff or party subset is
therefore private by default even when it uses the standard chat type.

Vanilla private types (whisper and team command chat) and one-player overlays
(action bars in `system_chat`) are never public, even under a custom
visibility predicate. Private chat is never scene data: `privateChat` chooses
`STATE` (default) or `DROP`. In state it belongs to the recipient's subject
state track, using the recipient's latest anchor; it is never replayed as
public chat. Public chat is matched by `DeliveryMatcher` and recorded once per
scene event.

### Public announcements

Titles and action bars are `CONFIGURABLE` and `SAFE` to play back, not
viewer-local discarded data. Their delivery audience is `ANNOUNCEMENT` and
they are world-wide. By default `CapturePolicy.includePublicAnnouncements()`
is `false`, so they are not recorded. When enabled, an announcement is
recorded only when every online player received it; the delivery matcher
records it once, and playback replays the packet unchanged. Partial recipient
deliveries are dropped rather than treated as public or private chat.

### Shared state and boss bars

Boss bars, the tab list and mob effects declare `SHARED_STATE`. Boss bars keep
their per-world reference-counted capture from case 022: an add is kept as a
full state, an update only while the bar is active in the recipient's world,
and a remove only when it removes the last recipient in that world. The
checkpoint writes a full add for every bar active in that world. If the last
recipient disconnects without a remove packet, capture publishes a synthetic
remove at the close before dropping the recipient; linear playback and a seek
after the disconnect therefore agree on the bar's absence.

Mob-effect packets are sent only to the affected player or a vehicle's
passengers, so they are captured from those connections and keyed by entity
and effect. Hurt animation is personal feedback for the hit player and is
discarded instead of becoming scene state.

A message the server sends as player chat to some recipients and as disguised
chat to recipients that hide the sender is recorded once per form.

### Private effects and state

A `PRIVATE_RECIPIENT` copy (an unconfirmed `SERVER_AUTHORITY` copy, a
`RECIPIENT_EFFECT`, or a private chat message) follows
`CapturePolicy.privateEffects(...)`:

| Route | Meaning |
|---|---|
| `DROP` | never record the private copy |
| `STATE` (default) | keep it in the recipient's subject state track |
| `SCENE` | explicitly promote each private copy to scene data |

With the default `STATE`, a private copy is kept only for recording
participants. If the request has no explicit participants, every in-scope
player counts as a participant. A copy whose recipient is not a participant is
dropped; private state is placed at the recipient subject and its latest
`Argus` anchor (at most one tick old), so region scopes filter it by where the
recipient stood. Chat never uses `SCENE`: `privateChat` has only `STATE` and
`DROP`.

`SCENE` is an explicit permissive opt-in for effect copies. Each eligible
private copy is promoted with its own packet position and identity; because
effect packets such as per-player sounds carry per-call random seeds or
positions, the promoted copies may produce several scene frames rather than
one. `STATE` copies stay perspective information and are not replayed into the
viewer's scene.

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
packet, not only to `set_health` and `set_experience`. The participant
selection of private effects does not filter protocol recipient state.

A player's inventory and selected slot are not declared. The server does
not send a player every change of them: in creative mode the client sets
its slots itself, and while a container is open the inventory is updated
through that container's window. Argus therefore reads both every tick.
The state of entities nobody receives without opening them, such as the
chest of a llama, has no packet to capture either and is sampled too; see
[subject state](virtual-observer.md#subject-state).

## Thread boundary

The clientbound tap executes on a Netty event-loop thread. It must not read
mutable Bukkit, Paper, CraftBukkit, or NMS world state.

Clientbound packets are seen as objects by a channel handler at the tail of
each player connection's pipeline, before the server encodes them. The tap
never changes, drops or delays a packet. A definition reads the object
directly, and the packet is encoded once, for the frame.

Eyes, sampled world state and the hook of the server run on the server thread, the hook also on any thread a plugin sends from. The delivery
aggregator and capture-order allocator are shared across those threads:
timestamps, server ticks, sequence numbers, checkpoint barriers, delivery
windows and recording-scope filtering retain one ordering contract.

## Adapter responsibilities

Packet-driven capture is divided into small version-bound responsibilities:

- the capture bridge owns the connection handlers, connection anchors,
  delivery aggregator, capture ordering, the checkpoint flush and failure
  propagation;
- the clientbound definitions own context, distribution, packet delivery
  (identity and audience), recipient state and playback policy of their
  packet;
- the server hook hands the packets the server sends around a position to the
  bridge as authority evidence;
- the Argus platform owns the eye, sampled world state and player queries; and
- the playback rewriter owns session-local entity and UUID references.

Replay injection is not an event fallback. The version bridge first encodes a
rebuilt native packet with the live Paper codec, then writes the packet ID and
body from an anchor handler behind the connection's compression. Replay
traffic therefore never reaches the clientbound tap and is not recaptured. The
live outbound gate remains a channel handler whose sole responsibility is
suppressing conflicting live scene packets for that viewer.

The version-neutral core does not depend on Paper, CraftBukkit, NMS, or
Netty types. A new adapter may use different native packet classes, but it
must preserve these responsibility and thread boundaries.

## Validation requirements

Each adapter must test its own packet layouts and source decisions: every
clientbound definition against the live registry, the packet delivery
audience and identity of every definition recorded from players, the
distribution and scene membership of observable packets, and entity-reference
rewriting. The server hook has its own tests for the inserted call.

Generic tests continue to cover ordering, checkpoint boundaries, scope
routing, the delivery window and hook/ear ordering, chat coverage and
visibility, announcement opt-in, private-effect routes, merging of eyes,
buffering, seek reconstruction, and neutral-observer contracts. An adapter
test must not be replaced by a generic test when the asserted packet layout
differs between Minecraft versions.
