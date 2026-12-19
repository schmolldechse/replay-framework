# Version adapters

A version adapter connects the framework to one Minecraft version of Paper.
The runtime contains every adapter and, at startup, opens one through the
`PaperAdapterProvider` service (`PaperAdapterSelector`). The protocol version
is the primary key: a provider whose declared protocol matches the server is
selected. If several providers share that protocol, an exact Minecraft version
match wins; otherwise startup fails with an explicit ambiguity error. This lets
a Paper hotfix such as `26.3.1` use the 26.3 adapter when the protocol is
unchanged, while a hotfix-specific adapter still takes precedence. The opened
adapter then verifies its descriptor and registry fingerprint. A server whose
version and protocol have no adapter is not supported.

## Supported versions

| Minecraft | Module | Pinned Paper build | Document |
|---|---|---|---|
| 26.2 | `replay-adapter:paper-26_2` | `26.2.build.135-stable` | [Paper 26.2 adapter](paper-26.2.md) |
| 26.3 | `replay-adapter:paper-26_3` | `26.3.build.263-stable` | [Paper 26.3 adapter](paper-26.3.md) |

Start a development server of one version with
`runServer -PminecraftVersion=<version>`.

The [server hook](../virtual-observer.md#server-sends) has one list of target
methods for all versions, in `HookTransformer`. Every version module tests in
`ServerHookTargetTest` that its server has them; a new module needs that test.

A replay plays only on the Minecraft version it was recorded on: its manifest
names the adapter, the protocol version and the registry fingerprint, and
playback refuses a replay whose adapter does not match.

## What an adapter implements

Each adapter implements the [version contract](../virtual-observer.md#version-contract)
completely and on its own:

- one clientbound definition class for every PLAY clientbound packet of its
  version, named by the packet IDs of its version (see
  [packet definition layout](../packet-definition-layout.md));
- the native codec, the reading of the live registries into a
  `ProtocolSnapshot`, the eye and the platform queries of Argus, world
  snapshots and the capture, playback and scene hooks;
- its own tests.

Adapters share no code with each other. What is the same for every version
and needs no Minecraft server classes lives in `paper-common` (see
[architecture](../architecture.md#shared-paper-base-and-version-modules)):
the definition base classes and catalogs, `CaptureContexts`, the protocol
snapshot and `PaperPacketRegistry`, Argus, the channel handlers and the
capture, playback and checkpoint bridges.

## Drift check

The adapters intentionally implement their packets themselves, but a fix must
not silently land in only one version. `AdapterDriftTest` in `paper-common`
compares the production sources of the version modules after normalizing
version names, class prefixes, packet IDs and version strings. Every remaining
difference must be listed in
[replay-adapter/adapter-drift-allowlist.txt](../../replay-adapter/adapter-drift-allowlist.txt)
with a reason and the SHA-256 fingerprints of both normalized files. The test
fails on

- a difference that is not listed,
- a listed difference whose fingerprint changed, and
- an entry that no longer differs or points to a missing file.

The check covers `src/main` only; the test sources are not yet compared. The
normal build runs it, and the CI added by case 002 will run the normal build.
When a reviewed API change touches an allowlisted file, update its two
fingerprints in the same change. The failure message prints the actual values.

## Adding a version

1. Create `replay-adapter:paper-<version>` with the version's Paper dev
   bundle and add it to the runtime's dependencies.
2. Implement every packet of the version with its own definition class and
   test, and the hooks of the version contract.
3. Register a `PaperAdapterProvider` whose `minecraftVersion()` returns the
   version and whose `protocolVersion()` returns the protocol of its dev
   bundle, in `META-INF/services`.
4. Add every reviewed production difference to the drift allowlist, with a
   reason and both fingerprints.
5. Write `docs/adapters/paper-<version>.md` with the runtime baseline, the
   differences to the other adapters and the protocol inventory, and add the
   version to the table above.
