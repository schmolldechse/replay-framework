# Getting started

This guide installs the Replay Framework Paper runtime and connects a plugin to
its public Java API. The runtime owns all framework lifecycle work; consuming
plugins only use the `ReplayFramework` service after it has been published.

## Prerequisites

Prepare a Paper server with the following components:

- Paper on **Java 26**, in a Minecraft version that has an adapter. The
  [adapter index](adapters/README.md) lists the supported versions and
  their pinned builds.
- A reachable PostgreSQL database, preferably version 19. The framework uses it
  for the replay catalog, lifecycle state, leases, and metadata revisions.
- A store for the replays: a directory, Amazon S3, or SFTP.

The runtime creates and migrates its schema at every start, so the database user
needs the `CREATE` permission on the database.

## Install the runtime

1. Take the files from a [release](https://github.com/schmolldechse/replay-framework/releases),
   or build them with `.\gradlew.bat release`, which puts them into `build/release/`.
2. Copy `replay-runtime-paper-<version>.jar` into the server's `plugins/` directory.
3. Copy `replay-server-hook.jar` next to the server JAR and start the server with
   it as its Java agent:
   `java -javaagent:replay-server-hook.jar -jar paper.jar nogui`. Keep the file
   name, and replace it together with the plugin: the plugin disables itself
   without the agent and with the one of another release, also on a server that
   only plays replays ([server sends](virtual-observer.md#server-sends)).
4. Start the server once. The runtime creates
   `plugins/ReplayFramework/config.json` when it is missing.
5. Stop the server and configure PostgreSQL and the desired [stores](configuration.md#stores).
   The database password goes into `plugins/ReplayFramework/secrets/postgresql-password`,
   not into `config.json` ([secrets](configuration.md#secrets)). Then start the server again.

The generated configuration intentionally contains a store in a local
directory but not production database credentials. See
[Configuration](configuration.md) before attempting a production start.

On successful bootstrap, the runtime registers `ReplayFramework` with Paper's
`ServicesManager`. Bootstrap occurs asynchronously, so the service may not exist during
the first instant of another plugin's `onEnable` method.

### Libraries

The plugin JAR is a few megabytes. Paper resolves the libraries it needs
(jOOQ, Flyway, PostgreSQL, the connection pool, Guice, the S3 and SFTP
clients and what they depend on) from Maven when the server starts, through
the plugin's loader (`ReplayPluginLoader`). The first start therefore needs
network access; Paper keeps the files in the server's `libraries/` folder
afterwards. Paper downloads from its mirror of Maven Central. A server that
should use another mirror sets `PAPER_DEFAULT_CENTRAL_REPOSITORY`.

Libraries that Paper ships itself, in the same or a newer version (Netty,
Guava, Gson and SLF4J), are used from the server and not loaded a
second time. The list of libraries and their versions is generated from the
version catalog when the plugin is built (`replay-libraries.txt` in the JAR).

## Add the API to a plugin project

`replay-api` is the integration boundary; `replay-document` holds the types its
metadata and markers are written with. Gradle takes both from the files of a release:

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

Your project declares the Paper API itself, as every plugin does. Do not shade or
bundle the two: at run time they come from the installed runtime.

Declare the runtime as a Paper dependency in `paper-plugin.yml`:

```yaml
dependencies:
  server:
    ReplayFramework:
      required: true
      load: BEFORE
      join-classpath: true
```

`load: BEFORE` ensures your plugin is loaded after the runtime dependency.
The runtime still has an asynchronous bootstrap phase, so loading order alone
does not guarantee immediate service availability.

## Acquire the framework safely

The framework is published through Paper's service manager. It returns `null`
until the runtime has started:

```java
private ReplayFramework findFramework() {
    return getServer()
            .getServicesManager()
            .load(ReplayFramework.class);
}
```

If `findFramework()` returns `null`, the runtime is still starting. Listen for
its registration instead of polling:

```java
@EventHandler
public void onServiceRegistered(ServiceRegisterEvent event) {
    if (event.getProvider().getProvider() instanceof ReplayFramework framework) {
        setUp(framework);
    }
}
```

Register the listener before you look the service up, so that it cannot appear
in between. Do not instantiate `ReplayFramework` yourself.

Once acquired, retain the interface reference and use only its public
services:

```java
ReplayDefaults defaults = framework.defaults();
RecordingService recordings = framework.recordings();
PlaybackService playbacks = framework.playbacks();
ReplayService replays = framework.replays();
ReplayMetadataService metadata = framework.metadata();
```

## Threading model

The API separates Paper-bound inputs from asynchronous work:

- A `PlaybackRequest` accepts a Paper `Player` at the integration boundary.
- Starting a recording, opening playback, catalog access, metadata access,
  seek/close operations, world switches, opening a replay for reading and every
  question to a `ReplayMoment` return `CompletionStage` values.
- `PlaybackSession.scene()` returns a copy of what the viewer was shown;
  its `entities()` and `entity(int)` answer immediately.
- `PlaybackSession.play()`, `pause()`, and `speed(...)` are non-blocking.

Never synchronously wait for a returned stage on the server thread. When a
completion callback must touch Bukkit state, schedule that small part through
the Paper scheduler. Keep chat filters and event listeners fast; framework
events may be delivered off the server thread.

## Your first integration

This section builds a small plugin with one command that records the player,
lists replays, plays one back and leaves it again. It uses only the calls
described above and shows the order in which an integration needs them. It
leaves out what a server would want around it: a world of its own for the
viewer, saving and restoring the player, controls and menus.
[Prepare the viewer](playback.md#prepare-the-viewer) explains that part, and
Replay Studio (`replay-studio`) is the complete integration.

The plugin keeps one recording and one playback per player:

```java
public final class MyReplayPlugin extends JavaPlugin implements Listener {

    private final Map<UUID, RecordingSession> recordings = new ConcurrentHashMap<>();
    private final Map<UUID, PlaybackSession> playbacks = new ConcurrentHashMap<>();
    private ReplayEventPublisher.Subscription events;
}
```

The maps are concurrent because framework callbacks and events can arrive
off the server thread.

### 1. Find the framework and subscribe once

The framework may not be published yet when your plugin enables, so look it
up when it is first needed and subscribe to its events at that moment:

```java
private ReplayFramework framework() {
    ReplayFramework framework = findFramework(); // see "Acquire the framework safely"
    if (framework != null && events == null) {
        events = framework.events().subscribe(this, this::onReplayEvent);
    }
    return framework;
}
```

One subscription for the whole plugin is enough; the listener receives every
framework event and picks the ones it needs. It ends when your plugin is
disabled.

### 2. Return to the server thread

Every API call that does I/O returns a `CompletionStage` that completes on a
framework thread. One helper moves the result back onto the server thread and
reports failures to the player:

```java
private <T> void whenDone(Player player, CompletionStage<T> stage, Consumer<T> onSuccess) {
    stage.whenComplete((result, failure) -> getServer().getScheduler().runTask(this, () -> {
        if (failure != null) {
            report(player, failure);
        } else {
            onSuccess.accept(result);
        }
    }));
}
```

What can go wrong arrives as a `ReplayException`, wrapped in the stage's
`CompletionException`. Choose the answer by its type
([failures](api-compatibility.md#failures)):

```java
private void report(Player player, Throwable failure) {
    Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
    player.sendMessage(switch (cause) {
        case ReplayNotFoundException missing -> "There is no such replay.";
        case IncompatibleReplayException incompatible -> incompatible.compatibility().describe();
        case ViewerBusyException busy -> "You are already watching a replay.";
        default -> "Failed: " + cause.getMessage();
    });
}
```

Never call `join()` or `get()` on the server thread instead: opening a replay
reads from storage and can take seconds.

### 3. Record

A request with an empty scope follows its participants through every world.
The defaults come from the runtime's configuration:

```java
void record(Player player, ReplayFramework framework) {
    RecordingRequest request = RecordingRequest.builder(framework.defaults())
            .title(player.getName() + "'s recording")
            .description("Recorded with /myreplay record")
            .scope(RecordingScope.builder().build())
            .participants(Set.of(player.getUniqueId()))
            .build();
    whenDone(player, framework.recordings().start(request), session -> {
        recordings.put(player.getUniqueId(), session);
        player.sendMessage("Recording replay " + session.replayId().value());
    });
}

void stopRecording(Player player) {
    RecordingSession session = recordings.remove(player.getUniqueId());
    if (session != null) {
        whenDone(player, session.stop(), result -> player.sendMessage("Stopped: " + result.status()));
    }
}
```

The builder starts from the runtime's budget and options and the default
capture policy; set only what differs. `stop()` finalizes the replay; it becomes playable once its status is
`AVAILABLE`. The framework keeps a recording running when a participant
leaves the server, so whether a quit ends it is your decision. This plugin
stops it:

```java
@EventHandler
public void onQuit(PlayerQuitEvent event) {
    RecordingSession recording = recordings.remove(event.getPlayer().getUniqueId());
    if (recording != null) {
        recording.stop();
    }
}
```

### 4. List replays

The catalog is queried asynchronously and returns one page:

```java
void list(Player player, ReplayFramework framework) {
    ReplayQuery query = ReplayQuery.builder()
            .status(RecordingStatus.AVAILABLE)
            .orderBy(ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.DESCENDING)
            .build();
    whenDone(player, framework.replays().query(query), page -> {
        for (ReplayMetadata replay : page.items()) {
            player.sendMessage(replay.replayId().value() + "  " + replay.title());
        }
    });
}
```

### 5. Play and leave

A playback needs the replay, the viewer and a placement. This plugin plays in
the viewer's current world, which must have the dimension the replay starts in;
a real integration supplies a world of its own per dimension
([prepare the viewer](playback.md#prepare-the-viewer)):

```java
void play(Player player, ReplayId replay, ReplayFramework framework) {
    PlaybackRequest request = PlaybackRequest.builder(framework.defaults())
            .replay(replay)
            .viewer(player)
            .observerPlacement(ObserverPlacement.automatic(player.getWorld()))
            .build();
    whenDone(player, framework.playbacks().open(request), session -> {
        playbacks.put(player.getUniqueId(), session);
        session.play();
    });
}

void leave(Player player) {
    PlaybackSession session = playbacks.remove(player.getUniqueId());
    if (session != null) {
        whenDone(player, session.close(), snapshot -> player.sendMessage("Playback closed."));
    }
}
```

A session opens paused at the start; `play()` starts the timeline. At the end
of the recording it stops with status `ENDED` and stays open, so the viewer
can seek back. Only `close()` ends it.

### 6. React to the end of a playback

A playback can also end without your plugin closing it: the viewer leaves the
server, the framework is disabled, somebody deletes the replay, or playback
fails. Every session reports
its end exactly once through `PlaybackCompleted`, with the reason:

```java
private void onReplayEvent(ReplayEventPublisher.ReplayEvent event) {
    if (!(event instanceof ReplayEventPublisher.PlaybackCompleted completed)) {
        return;
    }
    // forget the session, unless a newer one replaced it
    playbacks.computeIfPresent(completed.viewerId(),
            (viewer, session) -> session.id().equals(completed.sessionId()) ? null : session);

    String message = switch (completed.reason()) {
        case CLOSED -> null;              // our own leave(), already answered
        case VIEWER_DISCONNECTED -> null; // the viewer is gone
        case RUNTIME_SHUTDOWN -> "The server is stopping.";
        case REPLAY_DELETED -> "This replay was deleted.";
        case FAILED -> "Playback failed: " + completed.failureCode().orElseThrow();
        default -> "Playback ended.";  // a later release may add reasons
    };
    if (message != null) {
        getServer().getScheduler().runTask(this, () -> {
            Player player = getServer().getPlayer(completed.viewerId());
            if (player != null) {
                player.sendMessage(message);
            }
        });
    }
}
```

To follow one session only, use `session.completion()` instead of the
subscription: the stage completes with the same event, also for a listener
that attaches late. `RecordingSession.completion()` does the same for a
recording.

Your plugin needs no quit handling for playbacks: the framework closes the
playback of a viewer who leaves the server and reports `VIEWER_DISCONNECTED`.
That event and `RUNTIME_SHUTDOWN` are delivered on the server thread inside
the quit or the shutdown, which is where an integration restores a viewer it
changed ([why a session ended](playback.md#why-a-session-ended)). The other
reasons may arrive on any thread, hence the scheduled task.

### 7. Clean up on disable

Plugins that depend on the framework are disabled before it, so a plugin
ends its own sessions in `onDisable`:

```java
@Override
public void onDisable() {
    if (events != null) {
        events.close();
    }
    recordings.values().forEach(RecordingSession::stop);
    playbacks.values().forEach(PlaybackSession::close);
}
```

Close the subscription first: your listener should not react to sessions
your plugin is closing itself while it is being disabled. An integration that
changed its viewers restores them here too, synchronously, because Paper
saves the players after the plugins are disabled.

Register the command with Paper's `LifecycleEvents.COMMANDS` and call these
methods from it; the command tree itself is not part of the framework.

## Next steps

- Check what you may rely on in [API compatibility](api-compatibility.md).
- Create a replay with [Recording](recording.md).
- Provide a viewer experience with [Playback](playback.md) and
  [prepare the viewer](playback.md#prepare-the-viewer).
- Ask a replay for players, inventories and containers with
  [Reading a replay](reading.md); no viewer is needed.
- Add typed fields and catalog search through [Metadata](metadata.md).
- Tune database, stores, and resource budgets in
  [Configuration](configuration.md).
