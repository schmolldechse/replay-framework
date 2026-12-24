# How it works

This page explains how a recording is made and why a viewer can jump to any point of it. You do not need it to use the framework.

## Recording: observers instead of players

A recording could store the packets that the players on the server receive. It would then have gaps. A player never receives their own movement, nothing is recorded where nobody is, and the view of a dying player is interrupted.

The framework therefore adds observers of its own. The server sends an observer the same chunks, blocks and entities as a player at this position. Players and plugins do not see it, and it does not count as an online player.

![An arena of 160 by 96 blocks from above, covered by twelve fixed observers. Each one sees every entity up to 32 blocks away and is responsible for a cell of 40 by 32 blocks. A player who walks from one cell to the next is seen by two observers and recorded once.](images/observers.svg)

- **Regions** are covered with a grid of fixed observers. The distance between them follows from the shortest tracking range of the server, so that no entity is missed. They keep the chunks of the region loaded.
- **Followed players** each have one observer that moves with them. It stays where a player dies until the respawn, and for 30 seconds where a player logs out. In another world it is replaced by a new one.

When several observers see the same entity, it is recorded once. It appears when the first observer sees it and disappears when the last one loses it.

Three kinds of data do not reach an observer and come from elsewhere:

| Data | Source |
|---|---|
| sounds, particles, explosions, the progress of breaking a block | the Java agent, which reports what the server sends for a place |
| inventories, containers, health, experience, scoreboard, time and weather | read directly from the server when they change |
| public chat | the connections of the players |

## Tracks

A recording consists of several tracks, so that a playback only has to read what it shows:

| Track | One for each | Contents |
|---|---|---|
| global | recording | chat, player list, scoreboard and teams |
| terrain | world | chunks and blocks |
| world | world | entities, sounds, effects, boss bars, time and weather |
| subject | player, and entity with an inventory | inventory, health, food, experience |
| container | world | contents of chests and other containers |

A track is a sequence of packets with their times, divided into segments of up to 30 seconds. The segments are compressed separately.

## Seeking

Packets describe changes. The position of an entity at 2:10 follows from all its movements before. To avoid reading a replay from its beginning, all tracks store their complete state at regular intervals. This is a checkpoint.

![A seek to 2:10 in a recording with checkpoints every 30 seconds. The playback reads the checkpoint at 2:00 and the packets from 2:00 to 2:10 of the global, terrain and world track. The track of a player is read only when a viewer opens the inventory of this player. All other parts stay untouched.](images/seek.svg)

A seek reads the last checkpoint before its target and the packets between the two. The length of the replay does not matter for this.

Reading all chunks at once would stop the server for a moment. A checkpoint is therefore spread over several ticks and uses at most 2 milliseconds of each. Changes that happen in the meantime are applied to it. Chunks that have not changed since an earlier checkpoint are not stored again.

## Playback

Every viewer has a session with an own clock. The session loads the segments around its position, sends the packets that are due and waits when the connection of the viewer is too slow.

Before a packet is sent, it is adapted to the viewer. Entities get new IDs, so that they cannot collide with entities of the server. Packets that would change the viewer's own health, inventory or game mode are left out. During a playback the viewer sees no chunks and entities of the world they are really in.

The client continues some movements on its own, such as falling items and rain. When a playback is paused, the framework stops this simulation in the client. The viewer can still move.

## End of a recording

When a recording ends, its files are closed and checked, then copied to the store. Only then does the replay become available. If the store or the database cannot be reached, the framework repeats the copy for up to 24 hours, also after a restart. A recording that is interrupted by a crash becomes `FAILED`. It is never offered as if it were complete.

Every file is listed with its SHA-256 hash. Before a playback the files are checked against it.

## Bound to a Minecraft version

A replay contains the packets of the Minecraft version it was recorded on. Packets, blocks and items have different numbers in every version. An adapter for each supported version reads and writes these packets, and the framework loads the one that fits the server. This is why a replay plays exactly as recorded, and why it does not play on another version.

## Modules

![Dependencies of the modules. Replay Studio and other plugins use only the API. The runtime puts together the core, the adapters, the stores and the database.](images/modules.svg)

| Module | Contents |
|---|---|
| `replay-api`, `replay-document` | the public API and its JSON types |
| `replay-core` | recording, playback, reading, metadata and deletion |
| `replay-format` | reading and writing the files of a replay |
| `replay-adapter:paper-26_2`, `paper-26_3` | the packets of one Minecraft version |
| `replay-adapter:paper-common`, `paper-nms` | what is the same for all versions, without and with access to classes of Minecraft |
| `replay-adapter:api` | the interface between the core and an adapter |
| `replay-adapter:server-hook` | the Java agent |
| `replay-storage:*`, `replay-database:postgresql` | stores and database |
| `replay-analysis` | reports about a replay |
| `replay-runtime-paper` | the plugin that contains and starts all of this |
| `replay-studio`, `replay-studio-resource-pack` | Replay Studio and its resource pack |
| `replay-viewer` | the web viewer |
