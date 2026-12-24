# What a replay contains

## Recorded

| Content | Details |
|---|---|
| World | chunks, blocks and block changes, biomes, light, time, weather and the world border |
| Players and entities | position, movement, equipment, skins, names, animations, status effects and health |
| Player state | inventory, hotbar, health, food and experience at every moment |
| Containers | the contents of chests, barrels, furnaces and other container blocks, and of animals and minecarts with a chest |
| Sounds and effects | what the server sends for the recorded area, for example steps, explosions and particles |
| Interface | boss bars, player list, the sidebar and teams of the main scoreboard, and pictures on maps |
| Public chat | messages that every online player received, with at least two players online |
| Markers | points in time that a plugin has set |

A region is recorded completely, no matter whether players are in it. A small area around it is recorded as well. When a recording follows players, it contains what is around these players.

## Not recorded

| Content | Reason |
|---|---|
| Private messages, team chat, staff chat and command output | Only messages to everyone are recorded. |
| Holograms, block changes, sounds, particles and sidebars that a plugin sends to single players | They belong to these players and not to the scene. A sidebar of a personal scoreboard can be selected through the [plugin API](plugin-api.md#recording). |
| NPCs that only exist as packets | They are not part of the world. NPCs that are real entities are recorded. |
| Messages between a plugin and a client mod | They belong to the mod. |
| Voice chat | It is not supported. |
| `/tick rate` | A replay runs at its own speed. `/tick freeze` is recorded. |

## Limits of playback

- A replay can only be played and read on the Minecraft version it was recorded on. Its hotfixes are included as long as they do not change the network protocol. After a hotfix that does, older replays become playable again when the framework has been tested with it.
- The support for a Minecraft version stays in the framework until the next major version.
- A replay is played in the game. There is no export to a video file.
- Below normal speed, players and animals move slowly, while falling sand, rain and flying arrows keep their normal speed. The client simulates these itself.
- After a crash of the server, a recording that was still running is lost. One that had already ended is kept.

## Personal data

Replays contain personal data. The operator of the server is responsible for informing players and for deleting the data in time.

| Data | Where |
|---|---|
| names, UUIDs, skins, positions and actions of players | replay files in the store |
| public chat messages | replay files in the store |
| inventories, health and experience | replay files in the store |
| title, description, metadata and markers | database |
| parts of replays that were watched recently | disk cache of each server |
| names of players, worlds and named entities | reports and the diagnostics file of a replay |

Reports contain no UUIDs, no chat and no inventories. The packet inspector shows everything and is therefore turned off by default. To record without chat, a plugin sets `includeChat(false)`.
