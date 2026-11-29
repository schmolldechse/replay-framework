# Format versioning

> **Status: proposed, not implemented.** This document specifies how the
> replay format evolves. It replaces the single `formatRevision` that the
> manifest, the adapter descriptor and the catalog share today. Introduced
> together with the [diagnostics](diagnostics.md) work (#17).

A replay is written once and never changed. The format around it must still
evolve: new optional data such as `diagnostics.json`, new binary layouts,
new adapters. The rules below make sure that such a change never makes an
existing replay unplayable without saying so, and that a reader that cannot
play a replay says exactly why.

## Goals

- **Old replays stay playable.** A newer framework reads every replay an
  older framework of the same format version wrote.
- **Additive changes need no version bump.** Optional data is added without
  touching readers that do not know it.
- **Incompatibility is explicit.** A reader that cannot play a replay names
  the missing format version, feature or adapter. It never guesses and never
  fails half way through playback.
- **Independent axes.** The container, each binary artifact and the adapter
  payload are versioned separately, so a change in one does not invalidate
  the others.

Non-goal, by decision: playing a replay with an adapter of another Minecraft
version. Payloads are raw protocol packets; see [Limits](#limits).

## How other systems do it

| System | Mechanism | Taken over |
|---|---|---|
| ext4 | feature flags in three classes: *compat* (ignore), *ro_compat* (mount read-only), *incompat* (refuse) | named features with must-understand semantics; only two classes, because replays are never written again |
| git | `core.repositoryformatversion` plus `extensions.*`; an unknown extension stops every operation | integer major version plus required features |
| SQLite | separate read and write versions in the header | not needed: replays are immutable, a reader gate is enough |
| Apache Arrow | major version for breaks, minor versions add features that old readers must detect | detection instead of silent misreads |
| Protocol Buffers (and spark) | unknown fields are ignored, removed fields are reserved and never reused | unknown optional JSON fields are ignored, names are never reused |
| git rollout | readers learn a format first, writers switch later | a new feature ships readable before it is written by default |

## Version axes

| Axis | Where | Changes when | Reader rule |
|---|---|---|---|
| **Container version** | manifest field `format` | the manifest or the layout of the replay changes incompatibly | reads every version from `1` to its own; refuses a newer one |
| **Features** | manifest fields `requiredFeatures`, `optionalFeatures` | data is added | refuses a replay with an unknown required feature; ignores unknown optional features and their data |
| **Artifact version** | header of each binary artifact (`RFS1` segment, `RFI1` index, `RFC1` checkpoint) | the binary layout of that artifact kind changes | reads every version it ever wrote |
| **Adapter identity** | manifest `adapterId`, `protocolVersion`, `registryFingerprint` | the Minecraft version or the packet registry changes | needs an adapter with exactly this identity |
| **Payload version** | manifest `payloadVersion` | an adapter changes how it encodes checkpoints or packet routing for the same protocol | the adapter declares the range it plays |

The container version starts at `1` with this document. Everything the
format contains today is the baseline of version 1, so the current feature
lists are empty.

## Manifest

```json
{
  "format": 1,
  "requiredFeatures": [],
  "optionalFeatures": ["diagnostics"],
  "replayId": "d01d7054-2756-4908-8414-3a88f3221e31",
  "adapterId": "paper-26.3",
  "protocolVersion": 0,
  "registryFingerprint": "…",
  "payloadVersion": 1,
  "durationNanos": 0,
  "tracks": [],
  "files": []
}
```

- **Feature names** are lowercase, `[a-z0-9-]+`, and are never reused with
  another meaning. A feature that is retired keeps its name reserved in
  [the feature registry](#feature-registry).
- **Unknown fields.** A reader ignores unknown top-level fields and unknown
  fields inside objects it knows, unless they belong to a required feature it
  does not know, in which case it already refused the replay. A writer only
  writes a field that a feature or the container version defines.
- **Files** gain an optional `feature` attribute. Files of an unknown
  optional feature are not fetched and not verified by playback;
  `replay-diagnostics verify` verifies every file listed.

```json
{ "type": "DIAGNOSTICS", "path": "diagnostics.json", "sizeBytes": 18234, "sha256": "…", "feature": "diagnostics" }
```

Today every file must belong to a track (`tracks/<id>/…`). Files of a
feature may live outside the track directories.

## Compatibility check

One component, `ReplayCompatibility` in `replay-format`, decides whether a
replay can be played and is the only place that compares versions. It
returns one of:

| Result | Meaning |
|---|---|
| `PLAYABLE` | the format is supported and the active adapter matches |
| `UNSUPPORTED_FORMAT(version)` | the container version is newer than this framework |
| `UNKNOWN_REQUIRED_FEATURE(names)` | the replay requires features this framework does not know |
| `UNSUPPORTED_ARTIFACT(kind, version)` | an artifact uses a binary version this framework cannot read |
| `ADAPTER_MISSING(adapterId, protocolVersion)` | no adapter for the replay's Minecraft version is active on this server |
| `ADAPTER_MISMATCH(reason)` | the adapter is present but its registry fingerprint or payload version range does not match |

- Playback runs the check before it opens a session and reports the result in
  the failure instead of a generic `IncompatibleAdapterException`.
- `ReplayService` exposes the result per replay, so a replay browser can show
  why a replay cannot be played before a viewer tries.
- `replay-diagnostics inspect` prints the result for the replay and lists the
  adapter it needs.

This replaces the exact equality checks in `ReplayManifest`,
`ReplayManifestCodec`, `SegmentHeader`, `ReplayIndexReader`,
`ReplayCheckpointReader`, `ReplayArtifactPublisher`, `ReplayFinalizer` and
`DefaultPlaybackService`.

## Adapter

`AdapterDescriptor.adapterFormatRevision` is replaced by

- `payloadVersion`: the version this adapter writes, and
- `playablePayloadVersions`: the inclusive range it plays.

The container version no longer appears in the adapter. An adapter change
that only adds packet definitions or fixes playback keeps the payload
version. A change to the checkpoint encoding or to the meaning of recorded
packets increases it and keeps the older versions playable for as long as
the adapter exists.

## Catalog

The catalog column `format_revision` becomes `format_version`, and a column
`payload_version` is added. The catalog does not decide compatibility; it
stores what the manifest says so that listings can be filtered. The
playback check compares catalog and manifest for consistency as today.

## Rules for changes

1. **Add, don't change.** New data is an optional feature. A feature becomes
   required only when a reader that ignores it would play the replay wrongly.
2. **Readers first.** A new artifact version or container version is first
   readable in a release, and written by default only in a later one.
3. **Never remove a reader.** Code that reads a released version stays. It
   may be isolated (one reader class per version) but not deleted.
4. **No in-place upgrade.** Stored replays are pinned by digests. A future
   `replay-diagnostics migrate` writes a new replay and keeps the original.
5. **Every change is listed** in the feature registry or the version history
   below, with the release that first reads and first writes it.

## Compatibility corpus

`replay-format/src/test/resources/compat/` holds one small golden replay per
released container version, artifact version and payload version, recorded
by the framework itself. A test reads, verifies and decodes every replay in
the corpus with the current code and runs the compatibility check. A change
that breaks one of them fails the build. Large reference recordings, such as
the dense recording of #16, stay release assets.

## Feature registry

| Feature | Kind | Since | Content |
|---|---|---|---|
| `diagnostics` | optional | container 1 | `diagnostics.json`, see [diagnostics](diagnostics.md) |

## Version history

| Container | Segment | Index | Checkpoint | Notes |
|---|---|---|---|---|
| 1 | 5 | 3 | 5 | baseline. Replays of the earlier single `formatRevision` (5) are not migrated; the project starts over with an empty catalog |

## Limits

- A replay is played only by the adapter of the Minecraft version it was
  recorded with. Playing a 26.2 replay needs a 26.2 server. This is
  intended: version-independent playback is not part of the framework.
- An adapter that is removed from the runtime makes its replays
  `ADAPTER_MISSING`. Removing an adapter is therefore a documented decision
  in the [adapter index](adapters/README.md), never a side effect.
