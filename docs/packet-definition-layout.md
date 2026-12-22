# Naming and layout of packet definitions

This document defines only the naming and filesystem layout of version-specific
PLAY packet definitions.

Only clientbound packets have definitions. Serverbound packets are neither
recorded nor read; whatever they change reaches the recording through the eyes
and the server hook.

Every adapter defines every packet of its version itself, even when the packet
did not change between versions. Definitions are never shared between adapters;
only the Minecraft-free base classes in `paper-common` are.

## Tables

Each protocol domain has a table, `<Domain>PacketDefinitions`, that names all
its packets. A packet without logic is one row; its name and policy say
everything:

```java
viewerState("player_abilities"),
viewerEvent("player_combat_end"),
new PlayerInfoUpdatePacketDefinition(),
recipientState("set_health"),
```

| Row | The packet | Recorded |
|---|---|---|
| `discarded` | belongs to the live connection | no |
| `discardedByView` | as above, for the view of one client | no |
| `viewerState` | state of the receiving client only | no |
| `viewerStateByView` | as above, following its view | no |
| `viewerEvent` | something that happened to the receiving client only | no |
| `recipientState` | state of the player who receives it | in that player's track |
| `configurable` | data the capture policy decides about | by policy |

The rows are the factories of `SimplePacketDefinition`. A packet that is read,
changed or built, or that has any other policy, has a class of its own.

## Class names

Every concrete packet class uses this form:

```text
<ProtocolIdentifierInUpperCamelCase>PacketDefinition
```

The name is derived mechanically: remove the `minecraft:` namespace, split the
identifier at `/`, `_` and `-`, convert every segment to UpperCamelCase and
append `PacketDefinition`.

| Identifier | Class |
|---|---|
| `minecraft:add_entity` | `AddEntityPacketDefinition` |
| `minecraft:forget_level_chunk` | `ForgetLevelChunkPacketDefinition` |

Neither the name nor the class contains the numeric packet ID. It belongs to
the running server and changes between versions; `PaperPacketRegistry` reads it
from the live registry. Tests ask `PlayPackets` for it.

Concrete definitions are `final` and package-private. Their filenames match
their class names exactly. The suffixes `Handler`, `Impl`, `Processor` and
`Adapter` are not used.

Shared abstract types use the form
`Abstract<Responsibility>PacketDefinition`.

## Production layout

Packet definitions form their own protocol layer. They are not children of
`capture`, `checkpoint` or `playback`.

Shared NMS-free abstractions live in:

```text
replay-adapter/paper-common/src/main/java/
└── dev/voldechse/replayframework/adapter/paper/packet/
    └── clientbound/          the base classes of the definitions and their catalog
        ├── capture/          whether a packet is kept, how it is distributed, its track
        ├── recipient/        the state of its receiver, copies to several players
        ├── checkpoint/       which part of a snapshot restores it
        └── rewrite/          what becomes of it before a viewer gets it
```

The definitions use these packages, never the other way round. Next to
`packet`, the package `adapter/paper/protocol/` holds `ProtocolSnapshot` and
`PaperPacketRegistry`, which compare an adapter's tables with the live
registries.

Every version module holds its definitions in the same packages, so the shared
tests find them in each version:

```text
replay-adapter/paper-<version>/src/main/java/
└── dev/voldechse/replayframework/adapter/paper/nms/
    ├── packet/
    │   └── clientbound/
    │       └── definition/
    │           ├── chat/
    │           ├── connection/
    │           ├── diagnostic/
    │           ├── effect/
    │           │   ├── animation/
    │           │   ├── mobeffect/
    │           │   └── sound/
    │           ├── entity/
    │           │   ├── movement/
    │           │   └── state/
    │           ├── player/
    │           ├── scoreboard/
    │           ├── ui/
    │           └── world/
    │               ├── block/
    │               ├── border/
    │               └── chunk/
    └── release/
```

`<version>` is the Minecraft version with `_` instead of `.`, for example
`paper-26_2`. `NmsClientboundPacketCatalog` joins the tables. The consumers of
the definitions (`argus`, `capture`, `checkpoint`, `playback`) are the same for
every version and live in the module `replay-adapter:paper-nms`; they get the
catalog through `AdapterVersion`.

The domain is determined by protocol responsibility, not by the current
capture or playback policy. A definition therefore stays in the same package
if it changes from viewer-local to replayable, from blocked to supported, or
gains capture-specific metadata.

| Package | Contents |
|---|---|
| `connection` | transport, session, cookie, resource-pack, configuration-transition and custom-payload packets |
| `diagnostic` | debug, game-test, query and warning packets |
| `world` | chunks, light, blocks, border, time, spawn, cache, registry tags and maps |
| `entity` | lifecycle, movement, metadata, equipment, attributes, effects, passengers, links, projectiles and player profiles |
| `player` | abilities, health, experience, camera, position, respawn, combat and other player-local state |
| `inventory` | serverbound container clicks, slots, held items, merchants and recipe books; clientbound container packets belong to `ui` |
| `chat` | player, system and disguised chat plus chat and command data |
| `scoreboard` | objectives, display slots, scores and teams |
| `ui` | titles, action bar, screens, containers, cooldowns, recipe books, dialogs, tab list, advancements, links and waypoints |
| `effect` | animations, particles, sounds, explosions, boss bars and other ordered scene effects |

A domain with many packets is split by subject, as `world` is into `block`,
`border` and `chunk`; what fits none of them stays in the domain's package.

Each package contains one public class with its [table](#tables), for example
`EntityPacketDefinitions` or `MovementPacketDefinitions`. Concrete definitions
remain package-private; the table exposes the immutable list and contains no
packet behavior. The table of a domain joins those of its subpackages.

Example:

```text
packet/clientbound/definition/connection/
├── ConnectionPacketDefinitions.java
├── LoginPacketDefinition.java
└── TickingStatePacketDefinition.java
```

## Ownership boundary

| Package | Owns |
|---|---|
| `packet` | protocol identifiers, native packet types, classification, distribution, recipient copies and state, decode/encode and packet-specific read/rewrite/rebuild logic |
| `argus` | the eye and the state Argus samples from the server |
| `capture` | the connection handlers, the version half of the server hook, source tagging, ordering and frame emission |
| `checkpoint` | authoritative snapshots and checkpoint ordering |
| `playback` | viewer session state, identity-map lifetime, reset, queueing, outbound channel injection, scene queries and interactions |

A packet definition may consume a narrow context supplied by capture or
playback, but it does not own listeners, schedulers, Netty handlers or viewer
lifecycles. Conversely, capture and playback do not contain switches over
individual protocol packet names.

## Test layout

A packet class has a test of the same name in the same package:

```text
src/test/java/.../packet/clientbound/definition/<domain>/<Name>PacketDefinitionTest.java
```

The test lies in `replay-adapter/paper-nms` when it holds for every version;
Gradle runs it against each adapter's own class. It lies in the version module
when Minecraft itself behaves differently there. What a shared test needs and a
version builds differently comes from `PacketFixtures` in the module's test
fixtures.

Rows have no test of their own: `SimplePacketDefinitionTest` checks what a row
means, and `PacketCoverageTest` states the expected policy of every packet.
