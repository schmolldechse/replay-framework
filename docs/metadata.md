# Metadata

Replay metadata consists of fixed catalog fields (`title` and `description`)
plus a typed, namespaced set of custom values. Each custom field declares its Java type, the
[codec](../replay-document/README.md) that turns a value into a JSON tree and back, and the
queries it permits. The same codec serves registration, persistence, revision
history, the browser editor, and query binding, so they cannot disagree.

## Register keys during plugin setup

Register every key before reading, writing, or querying it. A key is identified
by an Adventure namespaced `Key`; use a namespace owned by your plugin.

The simplest key names a class. The framework derives a strict codec for it:

```java
ReplayMetadataKey<String> ARENA = ReplayMetadataKey.of(
        Key.key("my_plugin", "arena"),
        String.class,
        QueryCapabilities.of(QueryCapabilities.Operation.EQUALITY));

// During startup, after the framework is available:
framework.metadata().register(plugin, ARENA);
```

The value does not have to be a primitive. A Java `record` is an immutable
value object with stable equality, which is what updates and queries need. Its
components become the keys of a JSON object, in declaration order:

```java
public record MatchMetadata(String gameMode, int round, boolean ranked) {
    public MatchMetadata {
        Objects.requireNonNull(gameMode, "gameMode");
        if (round < 1) {
            throw new IllegalArgumentException("round must be positive");
        }
    }
}

ReplayMetadataKey<MatchMetadata> MATCH = ReplayMetadataKey.of(
        Key.key("my_plugin", "match"),
        MatchMetadata.class,
        QueryCapabilities.of(QueryCapabilities.Operation.EQUALITY));
```

```json
{
  "my_plugin:match": {
    "gameMode": "duel",
    "round": 3,
    "ranked": true
  }
}
```

The value contract is non-null. A value of the wrong type is refused, never
coerced: `"yes"` is not a boolean and `1.5` is not an `int`. A failed check in
the record's constructor refuses the value as well.

### Trees

Records nest, and their components may be lists, sets, maps, and optionals of
anything the codec supports, including other records and enums. One value can
hold a whole match:

```java
enum Side { RED, BLUE }

record Kill(UUID killer, UUID victim, Duration at) {}

record Round(Integer number, Side winner, List<Kill> kills) {}

record Team(String name, Set<UUID> members) {}

record MatchSummary(
        String mode,
        Map<Side, Team> teams,
        List<Round> rounds,
        Map<UUID, Integer> score,
        Optional<Duration> overtime) {}

ReplayMetadataKey<MatchSummary> SUMMARY = ReplayMetadataKey.of(
        Key.key("my_plugin", "summary"), MatchSummary.class,
        QueryCapabilities.of(QueryCapabilities.Operation.CONTAINMENT));
```

```json
{
  "mode": "ranked",
  "teams": {
    "RED": { "name": "Red", "members": ["0b9f…", "5c41…"] },
    "BLUE": { "name": "Blue", "members": ["9e02…"] }
  },
  "rounds": [
    {
      "number": 1,
      "winner": "RED",
      "kills": [{ "killer": "0b9f…", "victim": "9e02…", "at": "PT12S" }]
    }
  ],
  "score": { "0b9f…": 2, "9e02…": 0 },
  "overtime": "PT30S"
}
```

Map keys are strings, UUIDs, or enum names. An empty `Optional` and a `null`
component are left out, and an absent list, set, map, or optional reads as
empty. Durations and instants are ISO-8601 strings.

When the value itself is generic, say so with a `ValueType`. The anonymous
subclass keeps the type arguments that a `Class` would lose:

```java
ReplayMetadataKey<List<Round>> ROUNDS = ReplayMetadataKey.of(
        Key.key("my_plugin", "rounds"),
        new ValueType<List<Round>>() {},
        QueryCapabilities.of(QueryCapabilities.Operation.EXISTENCE));

ReplayMetadataKey<Map<UUID, List<Kill>>> KILLS_BY_PLAYER = ReplayMetadataKey.of(
        Key.key("my_plugin", "kills_by_player"),
        new ValueType<Map<UUID, List<Kill>>>() {},
        QueryCapabilities.of(QueryCapabilities.Operation.CONTAINMENT));
```

A record may contain itself, so a tournament bracket is one value:

```java
record Bracket(String match, Optional<UUID> winner, List<Bracket> feeders) {}
```

### Your own codec

Pass a codec when the derived one does not fit: a sealed hierarchy, a
compact representation, or a shape that must stay fixed while the Java type
changes. A sealed interface needs one, because the derived codec cannot know
which implementation a JSON object stands for:

```java
sealed interface Highlight permits Clutch, Ace {}
record Clutch(UUID player, int against) implements Highlight {}
record Ace(UUID player, int round) implements Highlight {}

Codec<Highlight> highlight = UnionCodec.builder(Highlight.class)
        .variant("clutch", Clutch.class, RecordCodec.of(Clutch.class))
        .variant("ace", Ace.class, RecordCodec.of(Ace.class))
        .build();

ReplayMetadataKey<List<Highlight>> HIGHLIGHTS = ReplayMetadataKey.of(
        Key.key("my_plugin", "highlights"),
        new ValueType<List<Highlight>>() {},
        highlight.listOf(),
        QueryCapabilities.of(QueryCapabilities.Operation.EXISTENCE));
```

```json
[{ "type": "clutch", "player": "0b9f…", "against": 3 },
 { "type": "ace", "player": "9e02…", "round": 7 }]
```

[Documents](../replay-document/README.md) describes the codecs and how to write one.

### Rules

- A key belongs to the plugin that registered it until that plugin is disabled;
  then its stored values read as unknown values until it is registered again.
- A name takes one key. Registering the same instance again is safe; any other
  registration of the name is rejected.
- The registered codec reads and writes the values. A key you only read with has
  to declare the same type and query operations.
- A codec must be strict and deterministic. The same codec writes the current
  value, the revision, and the query parameter, and reads all of them back.
- A value that cannot be read fails with its path, for example
  `not a valid value for my_plugin:rounds: [1].kills[0].killer: expected UUID, got "not-a-uuid"`.
- Values that Gson stored before codecs existed stay readable: Gson wrote
  records with the same key and enum names.

Avoid an untyped JSON field when a domain type can state the contract.

## Read the current snapshot

```java
framework.metadata().get(replayId).thenAccept(metadata -> {
    String title = metadata.title();
    long revision = metadata.revision();
    metadata.value(MATCH).ifPresent(match -> {
        logger.info(match.gameMode() + " round " + match.round()
                + " (ranked=" + match.ranked() + ")");
    });
});
```

`ReplayMetadata` is immutable. It contains the replay ID, title, description,
current revision number, and the custom values split into two maps:

- `values()` holds the values of keys this server can decode through their
  registered codec. Use `value(ReplayMetadataKey<T>)` to retrieve a typed
  optional instead of casting the raw map yourself.
- `unknownValues()` holds every stored value this server cannot decode. That is
  the normal case for a key whose plugin is no longer installed, and also covers
  a registered key whose stored value no longer matches its codec. The raw
  document node and a compact JSON display are preserved, so the value can be
  inspected and removed later.

The same typed values are returned by `framework.replays().find(...)` and
`framework.replays().query(...)` as by `framework.metadata().get(...)`.
`values()` never contains a raw document node.

## Apply optimistic revisions

Updates are atomic and use optimistic locking. Read the current snapshot,
build a mutation using the revision you observed, then apply it:

```java
framework.metadata().get(replayId).thenCompose(current -> {
    MetadataMutation mutation = MetadataMutation.builder(replayId)
            .expectedRevision(current.revision())
            .title("Tournament final — corrected")
            .put(MATCH, new MatchMetadata("duel", 3, true))
            .build();
    return framework.metadata().apply(mutation);
}).thenAccept(updated -> {
    // updated.revision() is one greater than the observed revision.
});
```

A mutation is either a patch or a full replacement:

- A patch may change `title`, `description`, set custom values with `put`, and
  remove custom values with `remove`.
- `putRaw(Key, Node)` sets an unregistered key as an opaque JSON value. It is
  refused for a registered key; use the typed `put` so the codec stays the
  authority.
- `remove(Key)` removes any value without requiring a registration. This is how
  a stale key from a plugin that is gone is cleaned up.
- A patch that touches another key preserves every unknown value unchanged.
- A replacement uses `replaceWith(ReplayMetadata)` and cannot be combined with
  patch changes. Its unknown values are part of the new snapshot.
- Every mutation must specify a non-negative `expectedRevision` and make at
  least one change.

If another writer commits first, the operation fails with a
`MetadataConflictException` that names the expected and the current revision
([failures](api-compatibility.md#failures)). Reload the current snapshot, let the application resolve the conflict
where necessary, then create a new mutation from the new revision. Do not
blindly retry a stale overwrite, particularly for user-authored fields.

## Audit history

Every successful change makes a new revision, and earlier ones stay readable.
Revision 0 is the state the recording left: its title and description and what
it wrote itself, such as its markers. Load the full ascending history when an
audit or restore workflow needs it:

```java
framework.metadata().history(replayId).thenAccept(history -> {
    for (MetadataRevision revision : history) {
        logger.info(revision.revision() + " " + revision.operation());
    }
});
```

Each `MetadataRevision` has its number, a timestamp, the operation that made it
(`RECORDED` for revision 0, then `SET`, `REMOVE`, or `REPLACE`), and the
complete metadata snapshot at that revision. The history is never empty and
lives as long as the replay. It does not say who made a change; an integration
that needs to know records that itself. History is a durable audit trail;
framework events are not a replacement for it.

## Edit from a browser

`framework.metadataEditor()` opens a session in which a browser reads the
metadata and proposes changes over the [relay](diagnostics.md#relay). Nothing
is written until your plugin calls `apply` with the code of a proposal, so who
may start a session and who may confirm is yours to decide:

```java
framework.metadataEditor().start(replayId, listener).thenAccept(session -> {
    // hand session.link() to the person who asked
});

// later, when the same person confirms a code:
session.proposal(code).ifPresent(proposal -> {
    // show proposal.changes(), then
    session.apply(proposal.code());
});
```

The editor handles every key that `metadata().keys()` lists. It builds the
fields of a value from the [shape](../replay-document/README.md#shapes) of its
codec. Derived record codecs and the built-in codecs have one; a codec you write
yourself is edited as JSON unless you give it a shape with `shaped`. See
[editing from the viewer](diagnostics.md#editing-from-the-viewer) for the
rules.

Keys this server cannot decode are shown as raw JSON fields and can be removed
without a registration. A registered key whose stored value drifted is shown
the same way until its value fits the codec again. The editor therefore opens
for a replay whose plugin was removed; it no longer refuses the whole replay
because of one stale key.

## Query by fixed fields and metadata

`ReplayQuery` is a typed, PostgreSQL-independent query AST. The runtime
compiles it to the catalog backend without exposing SQL to integrations.

```java
ReplayQuery query = ReplayQuery.builder()
        .status(RecordingStatus.AVAILABLE)
        .where(MATCH, MetadataPredicate.equalTo(new MatchMetadata("duel", 3, true)))
        .orderBy(ReplayQuery.SortField.CREATED_AT,
                ReplayQuery.SortDirection.DESCENDING)
        .limit(25)
        .build();

framework.replays().querySummaries(query).thenAccept(page -> {
    for (ReplaySummary summary : page.items()) {
        // Render a catalog list.
    }
});
```

Multiple `where(...)` criteria are AND-linked. Available predicates are:

- `exists()` — requires `EXISTENCE` capability.
- `equalTo(...)` and `oneOf(...)` — require `EQUALITY` capability.
- `between(...)` — requires `ORDERING` capability.
- `contains(...)` — requires `CONTAINMENT` capability.

The builder rejects predicates or metadata sorting that the key did not
declare. It also supports fixed-field filters for status, adapter ID, creation
time range, and exact title, along with fixed-field and metadata ordering.

### Search inside a tree

`contains(...)` takes a partial value of the key's type and matches every
replay whose stored tree includes it (PostgreSQL `jsonb @>`). Leave out what
does not matter with `null` or an empty `Optional`; a list in the probe matches
when each of its elements is contained in some stored element. Replays in which
Alice killed Bob, in any round:

```java
MatchSummary aliceKilledBob = new MatchSummary(null, null,
        List.of(new Round(null, null, List.of(new Kill(alice, bob, null)))),
        null, Optional.empty());

ReplayQuery query = ReplayQuery.builder()
        .where(SUMMARY, MetadataPredicate.contains(aliceKilledBob))
        .build();
```

Primitive components are always written, so a probe cannot leave them out: an
`int number` would always search for round `0`. That is why `Round.number` is
an `Integer`. Use a box type for every component a probe should be able to
leave out.

`ReplayPage` returns immutable items and an opaque `nextCursor`. To retrieve a
later page, supply that cursor to a new `ReplayQuery`; never parse or modify
the cursor value.

## Markers

The framework registers one key itself: `replay:markers`
(`ReplayMarkers.KEY`), the list of [markers](recording.md#mark-points-in-time)
of a replay. In the editor each marker is a form that depends on its kind; a
kind is added with `framework.markers().register(plugin, markerKey)`. The key cannot be used
in queries.

## Catalog ownership

Use `framework.replays()` for catalog lookup, paged query, summaries,
[reading](reading.md) and deletion. `delete(replayId)` transitions an available or failed replay through
`DELETING`, removes its artifacts from the store that holds them, then removes
the catalog entry with its metadata and history. When that store cannot be
reached or is not listed on this server, the call fails and the replay stays as
it is. Treat the operation as asynchronous and do not offer deleted content for
playback.

The framework never deletes a replay by itself; there is no expiry. What it does
by itself is finish: a replay left in `DELETING` by an interrupted deletion is
deleted as soon as a server reaches its store, and calling `delete` again tries
it at once.

Everything servers keep of the replay goes with it:

| What | On the server that deletes | On others that share the catalog |
|---|---|---|
| playbacks | end with [`REPLAY_DELETED`](playback.md#why-a-session-ended) | the same, once they notice |
| packet inspections, browser sessions | end | the same |
| replays [opened for reading](reading.md) | answer no further question | the same |
| cached segments, report files | deleted | the same |
| the workspace of a failed recording | deleted | deleted, unless it holds a complete recording |

Other servers look every 15 minutes. They drop the data at once while the
replay is `DELETING`, and otherwise when the catalog has not known it for an
hour. Reports that were uploaded to a store are up to that store.

`ReplayDeleted` tells integrations that a replay is gone. It is raised once, on
the server that finished the deletion:

```java
framework.events().subscribe(plugin, event -> {
    if (event instanceof ReplayEventPublisher.ReplayDeleted deleted) {
        matches.forget(deleted.replayId());
    }
});
```
