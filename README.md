# Replay Framework

Replay Framework records what happens on a Paper server as Minecraft network
packets and plays it back to any player, with its own timeline per viewer.
Recordings are stored in configurable stores and listed in a
PostgreSQL catalog with typed, revisioned metadata.

The framework is a library for plugin developers. It provides a public Java
API for starting recordings, opening playback, querying the catalog and
inspecting a replay's players, entities and inventories. It does not provide
a fixed GUI, command tree, hotbar, resource pack or player-state policy.
[Replay Studio](#replay-studio) is a plugin that builds them on top of the
framework. [Getting started](docs/getting-started.md#your-first-integration)
builds a first integration step by step.

## How it works

![Capture with eyes and player connections, merge into one scene per world, store in tracks, persist to storage and catalog, and play back on independent viewer timelines.](docs/images/overview.svg)

- **Argus** gives every recording its own virtual observers. The server
  sends them chunks and entities like it does to players, but no player,
  plugin or player count can see them. A recording therefore does not
  depend on who is online, and nobody is missing from it, not even the
  recorded players themselves.
- **Tracks** keep a recording's data apart: one global track, the terrain and
  the scene of each world, and one track per subject with private state, such
  as a player's inventory or the chest of a llama. Playback reads only what
  the viewer watches.
- **Playback** rebuilds the scene from checkpoints and packet deltas on each
  viewer's own timeline, with seeking, five speeds and buffering against
  remote storage.

## Highlights

- Region recordings that run without any player present, and world
  recordings that follow players through every dimension.
- Inventories, held items, health and experience of players, and the
  inventories of villagers, minecarts, chested animals and more, at any
  point of a replay.
- Entity queries and click events for replay entities, for building
  inspection menus.
- Independent viewer timelines with pause, restart, absolute and relative
  seeking, and 0.25x to 4x speed.
- Replay artifacts in Local, Amazon S3 or SFTP storage, verified by digest.
- A PostgreSQL catalog with Flyway migrations, typed extensible metadata and
  a complete revision history.
- An asynchronous Java API; no HTTP or REST API.

## Support boundary

The runtime runs on **Java 26** and supports every Paper version that has a
version adapter; the [adapter index](docs/adapters/README.md) lists them with
the builds they are made for. An adapter also serves the hotfixes of its
version: at startup it checks that the server has every packet and method it
uses, and says what is missing when it does not. A replay contains raw protocol
packets and is tied to the adapter that produced it; it is not a portable video
and does not play on another Minecraft version. After a hotfix that changes the
protocol version, older replays play once the adapter was
[tested with both](docs/adapters/README.md#hotfixes).
Further versions are supported by adding an adapter that implements the
[version contract](docs/virtual-observer.md#version-contract).

The runtime needs no other server plugin. It requires a PostgreSQL database,
preferably version 19, even when the replays lie in a local directory.

## Documentation

Using the framework:

| Guide | Contents |
|---|---|
| [Getting started](docs/getting-started.md) | install the runtime, connect a plugin and build a first integration |
| [Recording](docs/recording.md) | scopes, participants, observers, budgets and the recording lifecycle |
| [Playback](docs/playback.md) | viewer sessions, timeline control, worlds, players and entities |
| [Reading a replay](docs/reading.md) | players, entities, inventories and containers at any position, without a viewer |
| [Metadata](docs/metadata.md) | typed fields, revisions and catalog queries |
| [Configuration](docs/configuration.md) | PostgreSQL, stores and resource limits |
| [API compatibility](docs/api-compatibility.md) | what an integration may rely on: versioning, failures and nullness |
| [Documents](replay-document/README.md) | the document kit: typed fields, codecs, records, schemas, migrations and JSON files |

How it is built:

| Document | Contents |
|---|---|
| [Architecture](docs/architecture.md) | modules and the data flow from capture to playback |
| [Argus: virtual observers](docs/virtual-observer.md) | eyes, their placement, scene merging and ambient sources |
| [Recording tracks](docs/recording-tracks.md) | track types, subjects, checkpoints, file format and the state API |
| [Capture source policy](docs/capture-source-policy.md) | which packet comes from which source, and how copies are merged |
| [Packet definition layout](docs/packet-definition-layout.md) | naming and placement of per-packet definitions |
| [Version adapters](docs/adapters/README.md) | the supported versions, what an adapter implements, and one document per adapter with the policy of every packet |

## Public API at a glance

After the runtime has completed its asynchronous bootstrap, plugins obtain
one `ReplayFramework` facade from Paper's service manager:

```java
ReplayFramework framework = Bukkit.getServicesManager().load(ReplayFramework.class);

RecordingService recordings = framework.recordings();
PlaybackService playbacks = framework.playbacks();
ReplayService replays = framework.replays();
ReplayMetadataService metadata = framework.metadata();
ReplayEventPublisher events = framework.events();
```

A recording that follows two players through every world, and the health of one
of them two minutes in:

```java
RecordingRequest request = RecordingRequest.builder(framework.defaults())
        .title("Speedrun")
        .description("Any%, two players")
        .scope(RecordingScope.builder().build())
        .participants(Set.of(runner.getUniqueId(), partner.getUniqueId()))
        .build();
framework.recordings().start(request);

// later, without anybody watching
framework.replays().open(replayId)
        .thenCompose(replay -> replay.at(Duration.ofMinutes(2)).state(RecordedSubject.player(runnerId)))
        .thenAccept(state -> state.flatMap(found -> found.aspect(SubjectState.VITALS))
                .ifPresent(vitals -> { /* health, food */ }));
```

Every operation that can perform I/O returns a `CompletionStage`. Do not
block the server thread with `join()` or `get()`; schedule Bukkit work back
onto the server thread. [Getting started](docs/getting-started.md) shows
lifecycle-safe service discovery.

## Build

The project is a Gradle Kotlin DSL multi-project build. The wrapper is
committed, so a fresh clone needs no local Gradle installation. Build the
Paper runtime with:

```powershell
.\gradlew.bat :replay-runtime-paper:jar
```

The server also needs the framework's Java agent,
`replay-adapter/server-hook/build/libs/replay-server-hook.jar`, and is started
with `-javaagent:replay-server-hook.jar`.

Use the artifact from `replay-runtime-paper/build/libs/` as the server
plugin. It holds only the framework's own code; the libraries it uses are
resolved by the server at startup ([libraries](docs/getting-started.md#libraries)). Build Replay Studio with:

```powershell
.\gradlew.bat :replay-studio:jar
```

Replay Studio's resource pack is downloaded from the release of its version.
A development build has none: upload
`replay-studio-resource-pack/build/libs/*.zip` and set `resource-pack.url`
and `resource-pack.sha1` (the `.sha1` file beside it) in
`plugins/ReplayStudio/config.yml`.

The `runServer` task starts a local Paper development server; choose the
version with `-PminecraftVersion=<version>` (see the
[adapter index](docs/adapters/README.md)).

| Module | Responsibility |
| --- | --- |
| `replay-api` | stable public Java API for plugin integrations |
| `replay-document` | document kit: JSON trees, codecs, schemas, migrations; exported by `replay-api`, used by the format ([documents](replay-document/README.md)) |
| `replay-runtime-paper` | Paper plugin that composes and publishes the framework, and loads its libraries at startup |
| `replay-core` | recording, tracks, playback, artifact, metadata and catalog orchestration |
| `replay-adapter:api` | contract between the core and a version adapter |
| `replay-adapter:server-hook` | a Java agent that hooks the server methods which send sounds, level events and block-breaking progress; the server is started with it ([server sends](docs/virtual-observer.md#server-sends)) |
| `replay-adapter:paper-common` | version-independent Paper parts: Argus, definition catalogs, recipient copies and state, and the shared capture, playback and checkpoint bridges |
| `replay-adapter:paper-nms` | the adapter code on Minecraft's server classes that is the same for every version: codecs, eye, world snapshots and the hooks the shared bridges call; every version module compiles its sources against its own server |
| `replay-adapter:paper-<version>` | one module per Minecraft version: its packets and what its server names or shapes differently ([index](docs/adapters/README.md)) |
| `replay-format` | track, segment, checkpoint, index and manifest codecs |
| `replay-analysis` | report of a stored replay: contents, density per second, integrity ([diagnostics](docs/diagnostics.md#replay-analysis)) |
| `replay-storage:*` | Local, S3 and SFTP artifact storage |
| `replay-database:postgresql` | the catalog, metadata and leases in PostgreSQL |
| `replay-studio` | Replay Studio, a plugin on top of the framework: commands, dialogs, overlay, hotbar, menus and viewer worlds |
| `replay-studio-resource-pack` | the resource pack of Replay Studio |

## Design principles

- **Public API only:** integrations use `replay-api`; core, adapter, storage
  and database types remain internal.
- **Packets as the source:** recordings consist of the packets the server
  builds, captured from observers and connections, never reconstructed from
  Bukkit events.
- **Integrity first:** a replay reaches `AVAILABLE` only after its artifacts
  have been finalized, verified and published. Queue overflow, corruption,
  storage errors, adapter errors and interrupted work result in `FAILED`.
- **Viewer isolation:** each playback session has its own timeline, speed,
  seek state, identity space and resource budgets.
- **Explicit integration:** the framework owns replay mechanics; the
  consuming plugin owns permissions, menus, hotbars, resource packs, viewer
  worlds and the restoration of the player's normal state.

## Replay Studio

Replay Studio (`replay-studio`) is not part of the runtime contract. It is
the plugin a server installs to use replays, and an example of an integration;
see its [README](replay-studio/README.md). It provides a `/replay` command tree,
replay dialogs, a playback overlay and hotbar, a resource pack, one viewer world
per dimension, a players menu that follows a recorded player into any world,
and an inventory view of players and entities that opens on right-click.

## License

Replay Framework is licensed under the [Apache License 2.0](LICENSE).
Third-party notices are in [THIRD-PARTY.md](THIRD-PARTY.md).
