# Replay Framework

Replay Framework records what happens on a Paper server and plays it back inside the game. A replay is not a video. It is the recorded world with its players, entities, chests and sounds, and each viewer moves through it freely.

![A replay at 2:10. The timeline shows what is recorded side by side: chat and player list, terrain, entities and sounds, the inventory of each player, and the contents of chests. At the chosen moment a viewer sees a fight, opens the inventory of a player and finds the diamonds that were in the chest a minute earlier.](docs/images/replay-content.svg)

## What it does

**Recording.** A recording covers one or more regions, whole worlds, or the surroundings of chosen players in every dimension. A region is recorded even when nobody is there, because the framework observes it itself and does not depend on what players see.

**Playback.** Each viewer has their own timeline with pause, seek and speeds from 0.25x to 4x. Several players can watch the same replay at different positions. A viewer can follow a recorded player through a portal into another world.

**Inspection.** At every position of a replay the inventories, health and experience of the players can be read, and the contents of chests and other containers. This works during playback and also without a viewer, for example in a moderation or statistics plugin.

**Storage.** Replays are stored in a local directory, in Amazon S3 or on an SFTP server. A PostgreSQL database lists them with their metadata.

## Two ways to use it

**On a server:** Replay Studio is the finished plugin. It adds the `/replay` command, menus, a playback overlay with controls in the hotbar and inventory views. [Installation](docs/installation.md) describes the setup from the database to the first replay.

**In your own plugin:** The framework has a Java API for recording, playback, reading and metadata. Replay Studio is built on the same API. [Plugin API](docs/plugin-api.md) shows how to use it.

## Requirements and limits

- Paper 26.2 or 26.3 with Java 26. Folia is not supported.
- PostgreSQL, also when the replays are stored in a local directory. Version 19 is recommended.
- A replay can only be played on the Minecraft version it was recorded on.
- What a plugin shows to single players only, such as a personal hologram, is not recorded.

[What a replay contains](docs/replays.md) lists what is recorded, what is not, and which personal data that includes.

## Documentation

| Page | For |
|---|---|
| [Installation](docs/installation.md) | setting up the server, Replay Studio and the web viewer |
| [Configuration](docs/configuration.md) | all settings with their defaults |
| [What a replay contains](docs/replays.md) | recorded data, limits and personal data |
| [Plugin API](docs/plugin-api.md) | recording, playing and reading replays from a plugin |
| [How it works](docs/how-it-works.md) | observers, tracks, seeking and the modules |
| [Resource pack](replay-studio-resource-pack/README.md) | drawing own dialogs with a font and negative spaces |
| [Contributing](CONTRIBUTING.md) | building, testing and changing the project |

## License

[Apache License 2.0](LICENSE). Replay Framework is not an official Minecraft product and is not associated with Mojang or Microsoft.
