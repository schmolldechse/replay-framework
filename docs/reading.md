# Reading a replay without a viewer

A replay can be asked what was recorded at any position without playing it to
anybody: where the players were, what somebody carried, what lay in a chest.
Nobody has to be online for that. Use it for moderation, statistics or an
anti-cheat; to show a replay to a player, open a [playback](playback.md).

```java
framework.replays().open(replayId).thenCompose(replay -> {
    ReplayMoment moment = replay.at(Duration.ofSeconds(90));
    return moment.state(RecordedSubject.player(playerId));
}).thenAccept(state -> state
        .flatMap(found -> found.aspect(SubjectState.INVENTORY))
        .ifPresent(inventory -> { /* inventory.items(): 27 slots */ }));
```

`ReplayService.open(...)` needs an `AVAILABLE` replay. It fails with the same
[exceptions](api-compatibility.md#failures) as opening a playback, among them
`IncompatibleReplayException` when this server lacks the adapter the replay was
recorded with.

## What a replay answers

`RecordedReplay` knows without reading anything further:

| Method | Returns |
|---|---|
| `startedAt()` | the time of position zero |
| `duration()` | the length of the replay |
| `worlds()` | the recorded worlds with their dimension |
| `subjects()` | the players and entities the replay keeps a state of |
| `at(Duration)` | the replay at a position; a position after the end is the end |

`ReplayMoment` reads the recording for each question and returns a
`CompletionStage`:

| Method | Returns | Reads |
|---|---|---|
| `players()` | every player the replay knows, with its location in whichever world it is | the global track and the track of every world, without chunks |
| `entities(Key)` | every entity of a world with type, position, name, health, equipment, effects and flags | the global track and the track of that world |
| `state(RecordedSubject)` | the inventory, held slot, vitals, experience and effects of a player, or the inventory of an entity; empty while it was not part of the recording | the subject's track |
| `container(Key, BlockPosition)` | the contents of a chest, barrel, furnace or other container block | the container track of that world |

A moment never moves. Ask it as often as you like, in any order; its answers
belong to one position. [Recording tracks](recording-tracks.md#api) describes
the aspects of a state.

A playback answers from the same place:
`PlaybackSession.scene().moment()` is the replay at the position the viewer is
shown, and equals `replay.at(...)` for that position.

## From a time to a position

`startedAt()` is the time the recording began, which is position zero: the end
of the first checkpoint, not the time somebody asked for the recording. A time
of the server's clock therefore lies at the difference:

```java
Instant when = Instant.parse("2026-12-23T14:03:22Z");
Duration position = Duration.between(replay.startedAt(), when);
if (!position.isNegative() && position.compareTo(replay.duration()) <= 0) {
    ReplayMoment moment = replay.at(position);
}
```

`ReplaySummary.startedAt()` has the same value, so the replays that cover a time
can be found before one is opened. It is empty for a recording that failed
before it began.

Sampled state, such as an inventory, is recorded once per tick. An answer for a
time within a tick is the state of the tick before or of that tick. To find an
event of your own again, [mark it](recording.md#mark-points-in-time) while the
recording runs.

There is no access by server tick. The counter starts anew with every server
start, so a stored number names no moment by itself, and a tick without a
packet leaves nothing in the recording to find it by.

## Cost and lifetime

A question reads the checkpoint before the position and the frames up to it.
Segments come through the disk cache that playbacks use too. The replay keeps
what it read last in memory, so going through a replay step by step costs much
less than jumping around in it.

A `RecordedReplay` has no `close()`. It holds no file and no connection, only
memory: the last segments and checkpoints of the tracks that were asked about,
a few megabytes for a usual replay. Drop the reference when you are done, and do
not collect hundreds of opened replays.

When a replay is [deleted](metadata.md#catalog-ownership), the server drops that
memory as well, and every further question fails with
`ReplayNotFoundException`.

## Limits

- A replay is read with the adapter it was recorded with, on a server of that
  Minecraft version. An adapter stays in the framework for the whole
  [major version](adapters/README.md#how-long-an-adapter-stays).
- What a replay refers to and the server does not have any more is
  [left out or replaced](adapters/paper.md#entries-the-server-does-not-have);
  `missingEntries()` names it.
- `entities(...)` is the scene as a seek would build it. A viewer who watched
  from the start can see entities at the very edge of the recorded area
  differently; see [coverage and
  checkpoints](virtual-observer.md#coverage-and-checkpoints).
- Chunks and blocks other than containers are not offered.
