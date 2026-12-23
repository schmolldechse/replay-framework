# Format versioning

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
| **Container version** | manifest field `format` | the manifest or the layout of the replay changes incompatibly | reads every version from its oldest readable version to its own; refuses a newer one |
| **Features** | manifest fields `requiredFeatures`, `optionalFeatures` | data is added | refuses a replay with an unknown required feature; ignores unknown optional features and their data |
| **Artifact version** | header of each binary artifact (`RFS1` segment, `RFI1` index, `RFC1` checkpoint) | the binary layout or the compression of that artifact kind changes | reads every released version it wrote |
| **Adapter identity** | manifest `adapterId`, `protocolVersion`, `numbers.packets` | the Minecraft version, its protocol or its packets change | needs the adapter with this ID and the same packets; another protocol version, as after some [hotfixes](adapters/README.md#hotfixes), only when the adapter was tested with both |
| **Payload version** | manifest `payloadVersion` | an adapter changes how it encodes checkpoints or packet routing for the same protocol | the adapter declares the range it plays |

Every version starts at `1` with the first release. Until then the formats
change without a new version, and a replay written by an earlier build may
not be readable.

## Manifest

```json
{
  "format": 1,
  "requiredFeatures": [],
  "optionalFeatures": ["diagnostics"],
  "replayId": "d01d7054-2756-4908-8414-3a88f3221e31",
  "adapterId": "paper-26.3",
  "protocolVersion": 0,
  "payloadVersion": 1,
  "numbers": {
    "packets": ["minecraft:bundle_delimiter", "minecraft:add_entity"],
    "registries": { "minecraft:enchantment": ["minecraft:aqua_affinity", "minecraft:bane_of_arthropods"] }
  },
  "durationNanos": 0,
  "barriers": [ { "elapsedNanos": 0 } ],
  "tracks": [],
  "files": []
}
```

- **Feature names** are lowercase, `[a-z0-9-]+`, and are never reused with
  another meaning. A feature that is retired keeps its name reserved in
  [the feature registry](#feature-registry).
- **Order of reading.** A reader checks `format`, then `requiredFeatures`,
  before any other field. An unknown required feature ends the read with
  "unsupported", naming the features, whatever else the manifest holds.
- **Unknown fields.** Past that gate a reader ignores unknown top-level fields
  and unknown fields inside objects it knows. A writer only writes a field
  that a feature or the container version defines.
- **Numbers.** A payload names packets and registry entries by number, and a
  server hands out the numbers of data pack registries when it starts: one
  added enchantment moves all that follow. `numbers` therefore lists the names
  behind them, each at the position of its number: the clientbound PLAY packets
  and every registry the server synchronizes to its clients.
- **Tracks.** A track's `type` is a namespaced identifier. The built-in types
  are `replay:global`, `replay:terrain`, `replay:world`, `replay:subject` and
  `replay:container`; each carries only its own fields. A type a feature
  brings also names that `feature`. A reader that does not know the type
  leaves the track out when the feature is optional, and lists its files as
  files of that feature, so they are still verified. A track type that is
  unknown and names no optional feature is damage.
- **Barriers.** The `barriers` list is the `BarrierTimeline` all tracks share:
  the position of an entry is its ordinal, its `elapsedNanos` its time. The
  first barrier lies at the start and none after the end.
- **Unknown values.** Subject kinds and file types are closed lists of a
  container version. A new one comes with a required feature or a
  new container version, so a value that is unknown past the gate is damage.
- **Files of a feature** have the type `FEATURE` and name their feature.
  They lie outside the track directories, and their feature must be listed
  in `requiredFeatures` or `optionalFeatures`. Because the type is the same
  for every feature, a reader parses the files of features it does not know.
- **Data an older reader may ignore** comes with an optional feature: as a
  file when it belongs to the replay as a whole, and as a track when it is
  a stream over time.
  Playback fetches only the files of the tracks it plays;
  the [replay analysis](diagnostics.md#replay-analysis) verifies every file listed.

```json
{ "type": "FEATURE", "feature": "diagnostics", "path": "diagnostics.json", "sizeBytes": 18234, "sha256": "…" }
```

`ReplayFormatVersions` in `replay-format` holds the written and the oldest
readable version of every artifact kind. `ReplayFeatures` lists the
features this framework knows.

## Compatibility check

Two places decide, each about one thing. `ReplayManifestCodec` decides whether
this framework can read the replay (container version, required features).
`CompatibilityCheck` in `replay-core` decides whether it can be played with the
active adapter and is the only place that compares the manifest with the
adapter. The result is the API type `ReplayCompatibility`:

| Result | Meaning | Failure code |
|---|---|---|
| `Playable` | the format is supported and the active adapter matches | |
| `UnsupportedFormat(version, newestSupported)` | the container version is newer than this framework | `UNSUPPORTED_FORMAT` |
| `UnknownRequiredFeatures(features)` | the replay requires features this framework does not know | `UNSUPPORTED_FORMAT` |
| `AdapterMissing(adapterId, protocolVersion)` | no adapter for the replay's Minecraft version is active on this server | `INCOMPATIBLE_ADAPTER` |
| `ProtocolUntested(recordedProtocol, serverProtocol)` | the adapter is active, but the server has another protocol version than the one that recorded, and the adapter was not tested with recordings of both | `INCOMPATIBLE_ADAPTER` |
| `AdapterMismatch(reason)` | the adapter is present, but its payload version range or its packets do not match | `INCOMPATIBLE_ADAPTER` |
| `StoreMissing(storeId)` | the [store](configuration.md#stores) that holds the replay is not configured on this server | `STORAGE_ERROR` |
| `StoreUnreachable(storeId)` | the store that holds the replay does not answer now | `STORAGE_ERROR` |

- **Playback** runs the check when it opens a replay and fails with an
  `IncompatibleReplayException` that carries the result.
- **Listings.** `ReplaySummary.compatibility()` gives the result for every
  replay of a catalog query without fetching its manifest: format version,
  adapter, protocol and payload version come from the catalog, and the stores
  are asked where the replays of the page are. An answer serves the lists of
  the next ten seconds, but before a store counts as missing all are asked
  anew. A list waits for them at most one second, and a store that keeps silent
  counts as unreachable until it answers. Features and the names of the packets
  are only in the manifest and are checked when the replay is opened.
- **Artifacts.** A segment, index or checkpoint whose binary version cannot
  be read raises `UnsupportedReplayFormatException` (kind and version) when
  it is read; playback reports it as `UNSUPPORTED_FORMAT`. The same
  exception reports a manifest of a newer container version or with an unknown
  required feature.
- The replay report names the adapter, protocol and payload version a replay
  needs. A replay that cannot be read gets no report, only the reason.

## Adapter

`AdapterDescriptor` carries

- `payloadVersion`: the version this adapter writes, and
- `oldestPlayablePayloadVersion`: with `payloadVersion`, the inclusive range
  it plays (`playsPayload(version)`).

The container version no longer appears in the adapter. An adapter change
that only adds packet definitions or fixes playback keeps the payload
version. A change to the checkpoint encoding or to the meaning of recorded
packets increases it and keeps the older versions playable for as long as
the adapter exists.

Other registries do not have to match. Each opened replay has a decoder of its
own that reads the payloads with the numbers of the recording, so another data
pack changes nothing. An entry the server does not have any more is
[left out or replaced](adapters/paper.md#entries-the-server-does-not-have).

## Catalog

The catalog stores `format_version` and `payload_version` next to the
adapter ID and the protocol version. It does not decide compatibility; it
stores what the manifest says, so that listings can be judged and filtered
without fetching manifests. Playback compares catalog and manifest for
consistency.

## Code layout

`replay-format` has one package per artifact kind. Each package holds the
model, the reader and the writer of its artifact:

| Package | Contents |
| --- | --- |
| `format` | versions (`ReplayFormatVersions`), features (`ReplayFeatures`), errors, `RawPacketFrame` |
| `format.track` | what every track has: `TrackType`, `TrackSpec`, `TrackKey`, `TrackId` |
| `format.track.type` | the types of this framework: `GlobalTrack`, `TerrainTrack`, `WorldTrack`, `SubjectTrack` and `ContainerTrack`, with `TrackTypes`, `TrackNames` and `WorldDimension` |
| `format.track.subject` | whose state a `SubjectTrack` holds and when: `SubjectSpec`, `TrackSubject`, `Presence` |
| `format.manifest` | `ReplayManifest`, `PayloadNumbers`, `ReplayManifestCodec` and the JSON layout `ManifestDocument` |
| `format.segment` | `SegmentHeader`, `ReplaySegmentReader`, `ReplaySegmentWriter` |
| `format.checkpoint` | `ReplayCheckpoint`, `StatePart`, `ReplayCheckpointReader`, `ReplayCheckpointWriter` |
| `format.index` | `ReplayIndex`, `SeekPoint`, `SegmentWindow`, `BarrierTimeline`, `ReplayIndexReader`, `ReplayIndexWriter` |
| `format.diagnostics` | `RecordingDiagnostics`, `RecordingDiagnosticsCodec` |
| `format.internal` | shared encoding, not API and left out of the Javadoc |

`format.internal` holds what the artifact packages share, once:

- `Json`: JSON files are records that mirror the file layout, mapped by
  Gson. The syntax is read strictly: valid UTF-8, one JSON object, no
  duplicate keys, no trailing values, so every reader sees the same
  document. The content is read tolerantly: unknown fields are ignored and
  absent ones are `null`; the document decides which fields it requires.
  Writing is deterministic: fields in record order, `null` left out.
  A document record (`ManifestDocument`) keeps the JSON layout apart from
  the model, so the model can change without changing the file, and the
  other way round.
- `Wire`: canonical unsigned VarInts and VarLongs, zigzag numbers and
  strict UTF-8 strings. Readers reject truncated, overlong, non-canonical
  and overflowing values.
- `BinaryArtifact`: the start of every binary artifact, magic and format
  version. The version is checked before anything else is read.
- `FrameCodec` and `FrameBody`: the frame records and the compressed body
  of segments and checkpoints. The body is one Zstandard stream of level 3; a
  reader rejects a window larger than the 2 MiB that level uses.
- `AtomicFiles`: every artifact is written to a temporary file, forced to
  disk and moved to its target without replacing anything, so a reader
  sees the complete file or none.

Every reader fails with `CorruptReplayArtifactException`, or with its
subclass `UnsupportedReplayFormatException` when a newer framework wrote
the artifact.

## Rules for changes

1. **Add, don't change.** New data is an optional feature. A feature becomes
   required only when a reader that ignores it would play the replay wrongly.
2. **Readers first.** A new artifact version or container version is first
   readable in a release, and written by default only in a later one.
3. **Never remove a reader.** Code that reads a released version stays. It
   may be isolated (one reader class per version) but not deleted.
4. **No in-place upgrade.** Stored replays are pinned by digests. A future
   migration tool writes a new replay and keeps the original.
5. **Every change is listed** in the feature registry or the version history
   below, with the release that first reads and first writes it.

## Compatibility corpus

`replay-format/src/testFixtures/resources/golden/` holds small replays that real
servers recorded, at least one for every version that is still read and for
every adapter and payload version. Three tests read them with the current code:

- `replay-format` reads and writes every file again and expects the same bytes,
- `replay-analysis` checks every digest, time and anchor, and
- every adapter reads its replays on a server with another data pack and
  expects what `content.txt` says: players, entities, items, states, biomes.

A change that breaks one of them needs a new version. Until the first release
it replaces the replays instead. After it, a golden replay is never changed or
removed, and a new version adds one. The adapter's test writes what it read to
`build/golden/` of its module; compare that with what was recorded before it
becomes the `content.txt` of a new replay.

## Feature registry

| Feature | Kind | Since | Content |
|---|---|---|---|
| `diagnostics` | optional | container 1 | `diagnostics.json`, see [diagnostics](diagnostics.md) |

## Version history

| Container | Segment | Index | Checkpoint | Notes |
|---|---|---|---|---|
| 1 | 1 | 1 | 1 | first format: typed [tracks](recording-tracks.md) with the fields their type defines, one shared `barriers` timeline, an index per track with one anchor per barrier and one time window per segment, checkpoints made of parts that may name a base. Segment and checkpoint headers hold no compression code; the version fixes it. The manifest names the packets and registry entries behind the numbers in the payloads |

## Limits

- A replay is played only by the adapter of the Minecraft version it was
  recorded with. Playing a 26.2 replay needs a 26.2 server or one of its
  hotfixes. This is intended: version-independent playback is not part of the
  framework.
- When a hotfix changes the protocol version, replays from before it are
  `ProtocolUntested` until the adapter was
  [tested with both](adapters/README.md#hotfixes).
- An adapter that is removed from the runtime makes its replays
  `AdapterMissing`. No adapter is removed within a major version of the
  framework ([how long an adapter stays](adapters/README.md#how-long-an-adapter-stays)).
