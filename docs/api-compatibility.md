# API compatibility

`replay-api` is the public surface of the framework. This page says what an
integration may rely on from 1.0 on. Until 1.0 the project is pre-release and
any of it can still change.

## Versioning

The API follows [Semantic Versioning](https://semver.org). A patch release
changes no signature and no documented behavior. A minor release only adds.
Removing or changing something is a major release. Types and methods added
after 1.0 name the release that added them with `@since`.

## What an integration may do

- Call the services and sessions, and receive the values they return. These
  interfaces are implemented by the framework only; a minor release may add
  methods to them.
- Create requests and values through their builders, factories or public
  constructors. A minor release may add builder methods; an existing builder
  call keeps its meaning.
- Read values through their accessors. Do not deconstruct records in patterns:
  a minor release may add a component.
- Switch over enums and sealed types with a `default` branch. A minor release
  may add constants, events and permitted subtypes, and code without `default`
  then fails at run time.

## Failures

Invalid arguments and calls fail fast with the Java exceptions for them, such as
`IllegalArgumentException`. Everything an integration may have to handle is a
`ReplayException` from `dev.voldechse.replayframework.api.failure`, thrown by
the call or delivered as the cause of the returned stage's
`CompletionException`. Choose by type, never by message.

| Type | Meaning |
|---|---|
| `ReplayNotFoundException` | no replay has this ID |
| `ReplayStateException` | the replay's status does not allow the operation |
| `IncompatibleReplayException` | this server cannot read or play the replay, or lacks the store that holds it |
| `CorruptReplayException` | the stored artifacts are damaged |
| `ReplayStorageException` | the database or artifact storage failed |
| `RecordingFailedException` | a recording could not be started or stopped |
| `IncompatibleAdapterException` | no adapter fits this server |
| `MetadataConflictException` | the metadata revision moved on |
| `ProposalNotFoundException` | no open editor proposal has this code |
| `ViewerBusyException` | the viewer already has a playback session |
| `ViewerPlacementException` | the viewer cannot be placed |
| `FeatureUnavailableException` | disabled, busy or shutting down |

Failures of a recording or a replay itself extend `ReplayFailureException` and
carry a stable `ReplayFailureCode`; the same codes are stored in the catalog and
reported in events. Other types have none: the type says everything. Exceptions
of the database, the storage clients or the file format are causes at most.

## Nullness

Every API package is `@NullMarked` (JSpecify): a parameter or return value is
not null unless it is annotated `@Nullable`.

## Outside this promise

- The adapter SPI (`dev.voldechse.replayframework.adapter`) follows the server
  versions it binds to and changes with them.
- `replay-core`, `replay-format`, storage and database modules are internal.

The document kit in `replay-document` is public and covered.

## Verification

No tool compares releases yet, since there is no released baseline. A binary
compatibility check belongs to the release pipeline.
