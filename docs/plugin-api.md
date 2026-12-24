# Plugin API

The API consists of interfaces that the installed framework implements. A plugin compiles against `replay-api` and gets the implementation from the running server. This page explains how the parts work together. The Javadoc of the release describes every method.

- [Setup](#setup)
- [Recording](#recording)
- [Playback](#playback)
- [Events](#events)
- [Reading without a viewer](#reading-without-a-viewer)
- [Metadata and search](#metadata-and-search)
- [Failures](#failures)
- [Compatibility](#compatibility)

## Setup

The files of a release serve as a Gradle repository:

```kotlin
repositories {
    ivy("https://github.com/schmolldechse/replay-framework/releases/download") {
        patternLayout { artifact("v[revision]/[module]-[revision](-[classifier]).[ext]") }
        metadataSources { artifact() }
        content { includeGroup("io.github.schmolldechse") }
    }
}

dependencies {
    compileOnly("io.github.schmolldechse:replay-api:<version>")
    compileOnly("io.github.schmolldechse:replay-document:<version>")
}
```

Do not put the two libraries into your JAR. Declare the framework in `paper-plugin.yml` instead:

```yaml
dependencies:
  server:
    ReplayFramework:
      required: true
      load: BEFORE
      join-classpath: true
```

The framework connects to its database in the background and is available a moment after your plugin was enabled. Paper reports this with an event:

```java
@EventHandler
public void onServiceRegistered(ServiceRegisterEvent event) {
    if (event.getProvider().getProvider() instanceof ReplayFramework framework) {
        // The framework is ready.
    }
}
```

If your plugin is enabled later, `getServer().getServicesManager().load(ReplayFramework.class)` returns the framework immediately. It returns `null` as long as the framework is starting.

### Services

`ReplayFramework` gives access to everything else:

| Method | Purpose |
|---|---|
| `recordings()` | start recordings and find the running ones |
| `playbacks()` | show a replay to a player |
| `events()` | hear about recordings, playbacks and deleted replays |
| `replays()` | search, read and delete replays |
| `metadata()`, `metadataEditor()` | store own values with a replay and let somebody edit them in a browser |
| `markers()` | register kinds of markers |
| `diagnostics()` | reports about replays and playbacks, and the packet inspector |
| `defaults()` | the values from the configuration of the server |

### Threads

Methods that access files, the database or the network return a `CompletionStage`. It completes on a thread of the framework. Two rules follow from this:

- Never wait with `join()` or `get()` on the server thread.
- Return to the server thread before you use Bukkit, for example with `getServer().getScheduler().runTask(plugin, ...)`.

## Recording

```java
RecordingScope arena = RecordingScope.builder()
        .addRegion(new CuboidRegion(
                Key.key("minecraft:overworld"),
                new BlockPosition(-128, 60, -128),
                new BlockPosition(128, 180, 128)))
        .build();

RecordingRequest request = RecordingRequest.builder(framework.defaults())
        .title("Tournament final")
        .description("Round three, north arena")
        .scope(arena)
        .build();

framework.recordings().start(request).thenAccept(session -> {
    // The recording runs. Keep the session to stop it.
});
```

The scope decides what is recorded:

| Scope | Recorded area | `participants(...)` |
|---|---|---|
| one or more regions | the regions, also when they are empty | has no effect |
| one or more worlds, `addWorld(...)` | the surroundings of the players in these worlds | limits the recording to these players |
| empty | the surroundings of the players in every world | limits the recording to these players |

Everything near a followed player is recorded, including other players. `participants` selects whom the recording follows and not who is visible.

Further options of the request:

| Method | Purpose |
|---|---|
| `capturePolicy(CapturePolicy)` | records without chat, or filters messages |
| `budget(ReplayBudget)` | ends the recording at a maximum duration, size or number of packets. The replay stays playable. |
| `options(RecordingOptions)` | interval of the checkpoints, limits for observers, and the scoreboard to record |

`framework.defaults()` contains the values from the configuration of the server. Start from them and change only what your plugin needs.

### Ending a recording

`session.stop()` ends the recording. The replay can be played when its status is `AVAILABLE`:

```java
session.stop().thenAccept(result -> {
    if (result.status() == RecordingStatus.AVAILABLE) {
        ReplayId replay = result.replayId();
    }
});
```

A recording also ends at a limit of its budget, after an error or when the server stops. `session.completion()` reports the end in every case, with the same data as the event [`RecordingCompleted`](#recordings). A player who leaves the server does not end it.

### Markers

A marker is a point on the timeline, such as a goal or a kill. It carries a value of your own type:

```java
record Kill(UUID killer, UUID victim, String weapon) {}

static final MarkerKey<Kill> KILL = MarkerKey.of(Key.key("my_plugin", "kill"), Kill.class);

framework.markers().register(plugin, KILL);
session.mark(KILL, new Kill(killer, victim, "bow"), "<red>");
```

The last argument is the colour of the marker in the overlay of Replay Studio. The markers of a replay are read from its metadata with `metadata.value(ReplayMarkers.KEY)`. A replay holds up to 1,024 markers.

## Playback

```java
PlaybackRequest request = PlaybackRequest.builder(framework.defaults())
        .replay(replayId)
        .viewer(player)
        .observerPlacement(ObserverPlacement.automatic(viewerWorld))
        .build();

framework.playbacks().open(request).thenAccept(PlaybackSession::play);
```

The viewer is a player on your server. The framework sends the recorded world only to this player. It does not change the inventory, the game mode or the position after the playback. Your plugin prepares the player before and restores them afterwards:

![Division of work during a playback. The plugin saves the state of the player, moves them to a viewer world and opens the playback. The framework sends the recorded world until the playback ends, for whatever reason, and reports PlaybackCompleted. The plugin then restores the player.](images/playback-session.svg)

1. Save what you are going to change: position, inventory, game mode, health, experience and effects. Write it to a file, so that you can restore the player after a crash.
2. Open the playback in a world of your own, so that other players and mobs are not visible. The world needs the same dimension type as the recorded one. A replay from the nether does not open in an overworld.
3. Restore the player when `PlaybackCompleted` arrives. If `open` fails, restore the player immediately, because no event follows.

```java
framework.events().subscribe(plugin, event -> {
    if (event instanceof ReplayEventPublisher.PlaybackCompleted completed) {
        if (completed.reason().deliveredSynchronously()) {
            restore(completed.viewerId());
        } else {
            getServer().getScheduler().runTask(plugin, () -> restore(completed.viewerId()));
        }
    }
});
```

`deliveredSynchronously()` is true when the viewer leaves the server or the server stops. The event then arrives on the server thread and the player has to be restored immediately, because Paper saves the player right afterwards.

### Controlling the timeline

```java
session.pause();
session.speed(PlaybackSpeed.HALF);
session.seekTo(Duration.ofMinutes(2));
session.seekBy(Duration.ofSeconds(-10));
session.close();
```

At the end of the replay the session stops and stays open, so that the viewer can go back. Only `close()` ends it.

### Following a player into another world

A session shows one recorded world. `switchWorld` changes it and moves the viewer in one step:

```java
session.switchWorld(Key.key("minecraft:the_nether"), recorded ->
        viewer.teleportAsync(netherViewerLocation).thenAccept(moved -> {}));
```

The framework sends no packets until the move is finished. The target world again needs the dimension type of the recorded world.

## Events

The framework reports what happens to recordings, playbacks and replays:

```java
framework.events().subscribe(plugin, event -> {
    switch (event) {
        case ReplayEventPublisher.RecordingCompleted completed -> announce(completed);
        case ReplayEventPublisher.PlaybackBlockInteracted clicked -> showContents(clicked);
        default -> { }
    }
});
```

A listener receives the events of all plugins on this server, including those of Replay Studio. Every event contains the ID of its replay, and of its session if there is one. If you only wait for the end of a session you have started, use its `completion()` instead.

The subscription ends when your plugin is disabled. `subscribe` returns a `Subscription` with which you can end it earlier.

Four rules apply to every listener:

- **Threads:** Events arrive on threads of the framework. Return to the server thread before you use Bukkit. Only `PlaybackCompleted` sometimes arrives on the server thread, see [End of a playback](#end-of-a-playback).
- **Order:** A listener receives one event after the other, in the order in which they happened. If it takes long, only its own next events wait.
- **No history:** Events are not stored. What happened before you subscribed is not delivered later.
- **Errors:** An exception in a listener is logged. The recording, the playback and other listeners continue.

### Recordings

| Event | Arrives when | Contains |
|---|---|---|
| `RecordingStatusChanged` | a recording has begun, was stopped and is being saved (`FINALIZING`), has become available or has failed | `previous()`, `current()` |
| `RecordingCompleted` | a recording has ended, once for each | `finalStatus()`, `completionReason()`, `failureCode()` |

`finalStatus()` is `AVAILABLE` or `FAILED`. An available replay has a `completionReason()`: `MANUAL`, `SERVER_SHUTDOWN`, or the limit that was reached, `DURATION_LIMIT`, `BYTE_LIMIT`, `PACKET_LIMIT` or `SEGMENT_LIMIT`. A failed one has a [`failureCode()`](#failures).

If the server stops before a recording is saved completely, the next start finishes it. No event is sent for it then.

```java
private void announce(ReplayEventPublisher.RecordingCompleted completed) {
    if (completed.finalStatus() == RecordingStatus.AVAILABLE) {
        getLogger().info("The replay " + completed.replayId() + " can be played");
    } else {
        getLogger().warning("The recording failed: " + completed.failureCode().orElseThrow());
    }
}
```

### Playbacks

Every event of a playback contains `sessionId()`, `replayId()` and `viewerId()`.

| Event | Arrives when | Contains |
|---|---|---|
| `PlaybackOpened` | the replay is loaded. The session is paused at the start | `snapshot()` |
| `PlaybackStatusChanged` | the session plays, pauses, loads or reaches the end | `previous()`, `current()`, `snapshot()` |
| `PlaybackSpeedChanged` | the speed was changed | `previous()`, `current()`, `snapshot()` |
| `PlaybackSeeked` | a jump has arrived at its target | `requestedPosition()`, `appliedPosition()`, `snapshot()` |
| `PlaybackEntityInteracted` | the viewer clicked a player or another entity | `entity()`, `attack()`, `hand()` |
| `PlaybackBlockInteracted` | the viewer clicked a chest or another container with recorded contents | `world()`, `position()`, `block()`, `hand()` |
| `PlaybackBufferChanged` | parts of the replay were loaded or released | `snapshot()` |
| `PlaybackDiagnostic` | the playback had to wait, or a part loaded slowly | `kind()`, `duration()` |
| `PlaybackCompleted` | the session has ended and the viewer is free, once for each | `reason()`, `finalStatus()`, `failureCode()`, `snapshot()` |

`snapshot()` holds the position, the duration, the speed, the status and the loaded range at that moment.

At the end of the replay the status becomes `ENDED`. The session stays open, so this is a `PlaybackStatusChanged` and not a `PlaybackCompleted`.

A click tells what the viewer has clicked. The contents come from the session:

```java
private void showContents(ReplayEventPublisher.PlaybackBlockInteracted clicked) {
    framework.playbacks().active(clicked.sessionId()).ifPresent(session -> session.scene().moment()
            .container(clicked.world(), clicked.position())
            .thenAccept(found -> found
                    .flatMap(chest -> chest.aspect(SubjectState.INVENTORY))
                    .ifPresent(inventory -> { /* inventory.items() */ })));
}
```

### End of a playback

`PlaybackCompleted` arrives exactly once for every session that was opened. The reason decides about the thread:

| `reason()` | Cause | Thread |
|---|---|---|
| `CLOSED` | a plugin called `session.close()` | framework |
| `REPLAY_DELETED` | the replay was deleted while it was played | framework |
| `FAILED` | an error. Only then `failureCode()` has a value | framework |
| `VIEWER_DISCONNECTED` | the viewer leaves the server | server thread |
| `RUNTIME_SHUTDOWN` | the server stops or the framework is disabled | server thread |

For the last two `reason().deliveredSynchronously()` is true. The viewer has to be restored before the listener returns, because Paper saves the player right afterwards. These two do not wait for earlier events, so an event of the same session can still arrive after them. The example under [Playback](#playback) handles both cases.

### Deleted replays

`ReplayDeleted` arrives when the files, the database entry and the metadata of a replay are gone. Use it to delete what your plugin has stored about this replay. When several servers share a database, only the server that finished the deletion reports it.

## Reading without a viewer

A replay can be read at any position without playing it:

```java
framework.replays().open(replayId)
        .thenCompose(replay -> replay
                .at(Duration.ofSeconds(90))
                .state(RecordedSubject.player(playerId)))
        .thenAccept(state -> state
                .flatMap(found -> found.aspect(SubjectState.INVENTORY))
                .ifPresent(inventory -> { /* inventory.items() */ }));
```

| Question at a position | Answer |
|---|---|
| `players()` | all players of the replay with their location in every world |
| `entities(world)` | all entities of a world with type, position, name, health, equipment and effects |
| `state(subject)` | inventory, equipment, health, food, experience and effects of a player, or the inventory of an animal or minecart |
| `container(world, position)` | the contents of a chest or another container |

An answer is empty when the player, the entity or the container was not part of the recording at that time. `replay.startedAt()` is the time of position zero. The position of an event that you know by its time is the difference between the two.

During a playback, `session.scene().moment()` answers the same questions for the position that the viewer sees.

## Metadata and search

A plugin can store its own values with a replay and search for them. A key has a name, a type and the kinds of search it allows:

```java
record Match(String mode, int round, boolean ranked) {}

static final ReplayMetadataKey<Match> MATCH = ReplayMetadataKey.of(
        Key.key("my_plugin", "match"),
        Match.class,
        QueryCapabilities.of(QueryCapabilities.Operation.EQUALITY));

framework.metadata().register(plugin, MATCH);
```

Records, lists, maps, enums, `UUID`, `Duration`, `Instant` and `Optional` are converted to JSON automatically. For other types a key takes a `Codec`.

A change names the revision that you have read. If somebody else has changed the replay in the meantime, it fails with `MetadataConflictException` and nothing is overwritten:

```java
framework.metadata().get(replayId).thenCompose(current ->
        framework.metadata().apply(MetadataMutation.builder(replayId)
                .expectedRevision(current.revision())
                .put(MATCH, new Match("duel", 3, true))
                .build()));
```

Every change creates a new revision. `framework.metadata().history(replayId)` returns all of them.

A query finds replays by status, date and your own values:

```java
ReplayQuery query = ReplayQuery.builder()
        .status(RecordingStatus.AVAILABLE)
        .where(MATCH, MetadataPredicate.equalTo(new Match("duel", 3, true)))
        .orderBy(ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.DESCENDING)
        .limit(25)
        .build();

framework.replays().querySummaries(query).thenAccept(page -> page.items().forEach(replay -> {
    // replay.title(), replay.startedAt()
}));
```

| Predicate | Matches | Needs the operation |
|---|---|---|
| `exists()` | replays that have the value | `EXISTENCE` |
| `equalTo(...)`, `oneOf(...)` | equal values | `EQUALITY` |
| `between(...)` | values in a range | `ORDERING` |
| `contains(...)` | values that contain the given part, for example one kill in a list | `CONTAINMENT` |

`framework.replays().delete(replayId)` deletes a replay with its files and metadata. A replay that is being played ends for its viewers. One that is still being recorded cannot be deleted.

`framework.metadataEditor()` opens a session in which somebody edits the metadata in a browser. Your plugin decides who may start it and confirms each change.

## Failures

Wrong arguments throw the usual Java exceptions. Everything else arrives in the `CompletionStage` as a `ReplayException`, wrapped in a `CompletionException`:

| Exception | Meaning |
|---|---|
| `ReplayNotFoundException` | There is no replay with this ID. |
| `ReplayStateException` | The replay is not finished, has failed or is being deleted. |
| `IncompatibleReplayException` | This server cannot play the replay. `compatibility()` contains the reason. |
| `CorruptReplayException` | The files of the replay are damaged. |
| `ReplayStorageException` | The database or the store does not work. A later attempt can succeed. |
| `RecordingFailedException` | A recording could not be started or stopped. |
| `ViewerBusyException` | The player is already watching a replay. |
| `ViewerPlacementException` | There is no place for the viewer, or the world does not fit. |
| `MetadataConflictException` | The metadata was changed in the meantime. |
| `ProposalNotFoundException` | There is no open change from the browser with this code. |
| `FeatureUnavailableException` | The function is turned off, busy or shutting down. |
| `IncompatibleAdapterException` | The framework does not support this server version. |

A recording or a playback that fails while it runs has nobody who waits for a stage. Its event contains a `ReplayFailureCode` instead:

| Code | Meaning |
|---|---|
| `SERVER_CRASH` | The server stopped before the recording was finished. |
| `QUEUE_OVERFLOW` | More was happening than could be written. |
| `STORAGE_ERROR`, `DATABASE_ERROR` | The store or the database did not work. |
| `CORRUPT_DATA` | A file of the replay is damaged. |
| `INCOMPATIBLE_ADAPTER`, `UNSUPPORTED_FORMAT` | This server cannot read the replay. |
| `ADAPTER_ERROR`, `INTERNAL_ERROR` | An error in the framework. The log of the server contains the details. |

## Compatibility

`replay-api` and `replay-document` follow [Semantic Versioning](https://semver.org). All other modules are internal and can change in every release.

- Only the framework implements the services and sessions. A minor version may add methods to them.
- A minor version may add constants to enums and new events. Write a `default` branch in every `switch` over them.
- A minor version may add components to records. Read records with their methods and do not take them apart in patterns.
- Parameters and return values are never `null` unless they are annotated with `@Nullable`.

When your plugin is disabled, the framework removes its event subscriptions and its keys for metadata and markers.
