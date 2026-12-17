# Plugin contributions

A recording holds what the server itself knows. A plugin that shows content
only by packet, such as packet NPCs, holograms or the sidebar of a scoreboard
library, contributes it, so that it is in the replay too.

A contribution is a value, not a stream of loose packets: its `state()` gives
a client the whole content and goes into the stream when it enters a
recording and into every checkpoint; `send(packet)` records a change; `clear()`
removes it. A seek therefore shows the same as playing through.

```java
ContributionService contributions = framework.contributions();
PacketKey key = PacketKey.of(Key.key("arena", "sidebar"));
contributions.register(plugin, key);

PacketContribution sidebar = contributions.packets(
        key,
        ContributionScope.recording(session),
        new PacketValue() {
            public List<?> state() { return board.fullPackets(); }
            public List<?> clear() { return board.removePackets(); }
        },
        FrameworkValue.SCOREBOARD);

sidebar.send(scoreUpdate);   // any thread; order kept
sidebar.close();             // writes clear()
```

Packets are objects of the running server, so a plugin that contributes them
is bound to the Minecraft version, as every packet plugin is.

## Scopes

| Scope | Goes into | Track |
|---|---|---|
| `recording(session)` | that recording | global: visible in every world |
| `world(session, world)` | that recording | the world |
| `scene(world, position)` | every recording whose observers cover the position, also later ones | the world |

A recording must be running; a scene contribution needs none. Its position is
read every tick, so content can move.

## What may be contributed

| Packets | Scope |
|---|---|
| entities: add, remove, movement, data, equipment, passengers, attributes, animations | world, scene |
| teams, objectives, display slots, scores | recording |
| plugin channel messages, system chat, titles, action bar | recording |
| boss bars, player profiles, particles, sounds, level events, explosions | all |

Everything a viewer's client depends on is refused, and so are blocks and
chunks: they have one source already. `send` throws
`IllegalArgumentException` for a refused packet.

The replay gives contributed packets its own entity IDs, UUIDs, team names
and map IDs, like its own. Use entity IDs and UUIDs that no real entity of the
server has.

Sounds, particles and other events belong into `send`; a checkpoint holds only
what is state.

## Taking over a value

A recording or world contribution can take over `SCOREBOARD`, `BOSS_BARS` or
`PLAYER_LIST`. While it does, the framework records nothing of that value, so
there are never two sources. Replayed players need their profile: whoever takes
over the player list has to contribute it.

## Ownership

A key belongs to the plugin that registered it. When the plugin is disabled,
its contributions are closed, their `clear()` is written and the key is free.
A contribution whose `state()` or `clear()` throws loses its content in the
replay; the recording goes on.

The manifest of a replay lists every contribution with key, plugin and scope,
and every frame names its source.
