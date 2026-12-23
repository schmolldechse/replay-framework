# Version adapters

A version adapter connects the framework to one Minecraft version of Paper.
The plugin contains every adapter and opens the one for the running server.
What an adapter does is described in [the Paper adapter](paper.md).

## Supported versions

| Minecraft | Module | Built against | Tested protocols |
|---|---|---|---|
| 26.2 and its hotfixes | `replay-adapter:paper-26_2` | Paper `26.2.build.135-stable` | 776 |
| 26.3 and its hotfixes | `replay-adapter:paper-26_3` | Paper `26.3.build.263-stable` | 777 |

Start a development server of one version with
`runServer -PminecraftVersion=<version>`.

### How long an adapter stays

A replay can only be played and read with the adapter it was recorded with. An
adapter that a release contains therefore stays in every later release of the
same major version of the framework. Only a new major version may drop one, and
its release notes name it. Replays of a dropped adapter are kept and reported as
`AdapterMissing`; an older release of the framework still reads them.

## How the adapter is chosen

`AdapterLoader` in the runtime opens the adapter on the server thread:

1. **Version.** The first two numbers of the server's Minecraft version name
   the adapter: `26.3`, `26.3.1` and `26.3.2` all use `adapters/26.3/` in the
   plugin jar. The protocol version takes no part in it, because a hotfix can
   have another one. Pre-releases and versions without an adapter are refused.
2. **Members.** `LinkageCheck` reads the adapter's class files and looks for
   every class, method and field they name on the server. Without it, a method
   a hotfix removed would fail in the middle of a recording.
3. **Packets.** The adapter reads the server's packet registry when it opens.
   The server must have exactly the packets of the adapter's tables; the IDs
   are taken from the server.

If one of the last two does not match, the framework does not start and names
what is missing. If everything matches but the exact version is not one the
adapter was tested with, it starts and says so once in the log.

The adapters of all versions have the same class names. Each is loaded by its
own `AdapterClassLoader`, whose parent is the plugin's class loader, so they
never meet and only the chosen one is loaded.

The [server hook](../virtual-observer.md#server-sends) has one list of target
methods for all versions, in `ServerHookPoints`. The shared `ServerHookPointsTest`
checks in every version module that its server has them.

## Hotfixes

A hotfix needs no new version of the framework as long as the server passes
the checks above:

| The hotfix | Starts, records and plays its own recordings | Plays recordings made before it |
|---|---|---|
| keeps the protocol version (26.1 to 26.1.2) | yes | yes |
| has a new protocol version (26.4 to 26.4.1) | yes | after it was [confirmed](#confirming-a-hotfix) |
| has a new protocol version and other numbers for items or blocks (1.21.6 to 1.21.7) | yes | no, items would be wrong |
| has other packets or lacks a method the adapter uses (1.17 to 1.17.1) | no, the message names them | no |

A recording holds the numbers of the protocol it was made with. Servers with
the same protocol version agree on those of items, blocks, entity types and
everything else that is built into the client. Enchantments, biomes and the
other data pack registries are numbered by each server; the replay
[names them](../format-versioning.md#manifest). With another protocol version
only a test can tell whether the built-in numbers are the same, so
the replay is reported as `ProtocolUntested` until the adapter names both
protocols. A recording that had ended but was not yet published when
the server stopped is published after the update, with the identity of the
server it was made on.

### Confirming a hotfix

1. Run the adapter's tests against the hotfix:
   `./gradlew :replay-adapter:paper-26_3:test -Ppaper263=<paper build>`.
2. `GameRegistriesTest` names the game registries whose numbers changed. If a
   replayed packet refers to one of them (items, blocks and block states,
   entity types, particles, sounds, effects, attributes, data components),
   stop here: recordings are not interchangeable. The adapter still serves the
   hotfix; its users keep the older recordings for the older server.
3. All other tests must pass, except the one that expects the release itself.
4. Add the release with its protocol version to the module's
   `NmsAdapterVersion` and to
   the table above.

## What an adapter owns

Every adapter defines its packets itself. A version module contains

- a table per protocol domain that lists every PLAY clientbound packet of the
  version: one row for a packet whose name and policy say everything, and a
  class of its own for each packet that is read, changed or built (see
  [packet definition layout](../packet-definition-layout.md));
- in `nms.release`, the implementations of the two interfaces in `nms.version`:
  `AdapterVersion` with the adapter's name, tested releases and packets, and
  `MinecraftAccess` with the few places where the server's classes differ
  between versions;
- the tests of what this version does differently.

Everything else is the same for all versions and exists once, in
the module `replay-adapter:paper-nms`. It knows no version module; the version
modules depend on it. Minecraft's classes change between versions under the
same source, so each version module compiles the sources of `paper-nms` again,
against its own Paper, and only that result is in the plugin. The shared tests
run the same way, against each version's own packets. What needs no Minecraft
server classes at all lives in `paper-common`
(see [architecture](../architecture.md#shared-paper-base-and-version-modules)).

`paper-nms` itself is compiled against the newest version. An IDE therefore
shows it as a module of its own and resolves it from every version module. Its
`test` task runs only when it is named, for example to run a single shared test
from an IDE; it then uses the packets of the newest version.

## Packet drift check

A packet that did not change has the same class in every adapter, and a fix
must reach all of them. `PacketDriftTest` in `paper-common` compares the packet
classes of each version module with those of the version before it. A class
that differs is listed in the newer module's `packet-differences.txt` with a
reason and the fingerprints of both files. The test fails on

- a difference that is not listed,
- a listed class that changed in one of the versions, and
- an entry that no longer differs.

Its message contains the line to enter. The tables are not compared; the shared
`PacketCoverageTest` states what each packet's policy is meant to be.

## Adding a version

1. Create `replay-adapter/paper-<version>` with the build file of the version
   before it, the new Paper dev bundle, and copies of its packet tables,
   packet classes and `nms.release` classes. Name the version in its
   `NmsAdapterVersion`. Add the module to `settings.gradle.kts` and to
   `adapters` and `pinnedPaperBuilds` in `replay-runtime-paper/build.gradle.kts`,
   and let `paper-nms/build.gradle.kts` name it as the newest.
2. Compile it. The compiler names every packet class and every version class
   that no longer fits; change those. A difference in the shared code becomes
   a method of `MinecraftAccess`, which every version module implements.
3. Run the tests. The registry names new and removed packets: give each new
   one a row or a class and an entry in the module's `PacketFixtures`.
   `GameRegistriesTest` writes the registry contents of the version to
   `build/game-registries/`; copy the file to the resources of the module's
   test fixtures.
4. `RecordedNumbersTest` names a synchronized registry that is new; `StandIns`
   says what a replay shows for an entry of it the server does not have. Look
   for packets that carry such a number as a plain integer, which decoding does
   not translate; `RawNumbers` does it for those.
5. List the changed packet classes in `packet-differences.txt`.
6. Record a [golden replay](../format-versioning.md#compatibility-corpus) with
   the version.
7. Add the version to the tables here and in [the Paper adapter](paper.md),
   with what the version changed.
