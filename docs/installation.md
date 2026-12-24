# Installation

This page sets up a Paper server that records and plays replays with Replay Studio. The [web viewer](#web-viewer) at the end is optional.

![The parts of an installation. The Paper server holds two plugins and is started with the Java agent. It connects to PostgreSQL, which lists the replays, and to the store with the replay files. The optional viewer runs beside it and is opened in a browser.](images/installation.svg)

## Requirements

- A Paper server for Minecraft 26.2 or 26.3, including their hotfixes
- Java 26
- PostgreSQL. Version 19 is recommended, older versions are not tested
- Internet access on the first start. Paper then downloads the libraries of the plugin and keeps them in `libraries/`. `PAPER_DEFAULT_CENTRAL_REPOSITORY` sets another Maven mirror

## 1. Create the database

```sql
CREATE USER replay WITH PASSWORD 'choose-a-password';
CREATE DATABASE replay OWNER replay;
```

The framework creates its tables in the schema `replay_framework` and updates them after a new version is installed.

## 2. Add the files

A [release](https://github.com/schmolldechse/replay-framework/releases) contains files that belong together. The framework does not start with an agent of another release, and clients refuse a resource pack of another release.

| File | Location |
|---|---|
| `replay-runtime-paper-<version>.jar` | `plugins/` |
| `replay-studio-<version>.jar` | `plugins/` |
| `replay-server-hook.jar` | next to the server JAR |

## 3. Enter the connection

Create `plugins/ReplayFramework/config.json`. When the file is missing, the first start creates it with these values and then stops the plugin, because the password is still missing.

```json
{
  "postgresql": {
    "jdbcUrl": "jdbc:postgresql://127.0.0.1:5432/replay",
    "username": "replay",
    "password": { "file": "secrets/postgresql-password" }
  },
  "storage": {
    "active": "main",
    "stores": {
      "main": { "type": "local", "root": "replay-storage" }
    }
  }
}
```

Write the password into `plugins/ReplayFramework/secrets/postgresql-password`. The file contains nothing else. Only the user that runs the server should be able to read it.

All other settings have defaults. [Configuration](configuration.md) lists them, together with the settings for S3 and SFTP.

## 4. Start the server with the agent

```
java --enable-native-access=ALL-UNNAMED -javaagent:replay-server-hook.jar -jar paper.jar nogui
```

The agent reports the sounds, effects and block changes that the server sends to players. The framework does not start without it. `--enable-native-access` allows the compression library to load. Current Java versions only print a warning when it is missing, later ones will refuse the library.

The server is ready when the log contains these lines:

```
[ReplayFramework] Replay Framework enabled on Java 26
[ReplayStudio] Replay Studio services are ready
```

When something is wrong, the log names the setting and the reason:

```
[ReplayFramework] Replay Framework does not start:
config.json has 2 problems:
- postgresql.password: file secrets/postgresql-password does not exist in the plugin directory
- recording.maxSegmentDuration: must be positive
```

## 5. Record and watch

```
/replay record start "First replay" "A test at the spawn"
/replay record stop <session>
/replay list
```

This records the surroundings of all online players in every world. The message after the start contains a button that stops the recording. `/replay list` opens the menu in which a finished replay is played.

A part of a world is recorded with `world <world> region <from> <to>`, chosen players with `participants <players>`:

```
/replay record start "Arena" "Final" world minecraft:overworld region 0 60 0 160 120 96
/replay record start "Speedrun" "Two players" participants Alice
```

During playback the hotbar contains pause, rewind, forward, speed, restart, the list of recorded players and leave. A right-click on a player, an animal with a chest or a container shows its contents at this moment of the replay. Studio saves inventory, position and game mode of a viewer before the playback and restores them afterwards, also after a crash.

## Commands and permissions

Operators have all permissions. Other players have none until you grant them.

| Permission | Allows | Commands |
|---|---|---|
| `replay.list` | see the replays and their details | `list`, `info` |
| `replay.list.unavailable` | also see failed and unfinished replays | |
| `replay.play` | watch replays and control the own playback | `play`, `pause`, `resume`, `restart`, `seek`, `forward`, `rewind`, `speed`, `marker`, `leave` |
| `replay.record.start` | start a recording | `record start` |
| `replay.record.stop` | stop a recording | `record stop` |
| `replay.delete` | delete replays permanently | `delete` |
| `replay.metadata.read` | read metadata and its history | `metadata get`, `metadata history` |
| `replay.metadata.write` | change metadata | `metadata set`, `metadata remove`, together with `replay.metadata.read` also `edit` |
| `replay.report` | create a report about a replay | `report` |
| `replay.inspect` | read all packets of a replay, including chat and inventories | `inspect` |
| `replay.debug` | see measurements of recordings and playbacks | `debug` |

## Settings of Replay Studio

Studio needs no configuration. To change a setting, create `plugins/ReplayStudio/config.json`. Settings that are left out keep the values shown here.

```json
{
  "resourcePack": { "url": "" },
  "playback": { "markersInOverlay": true }
}
```

| Setting | Meaning |
|---|---|
| `resourcePack.url` | Address of the resource pack, if you want to host it yourself. It has to be the ZIP of the same release, because Studio contains its hash and clients refuse any other file. Clients need `https`. Empty means the address of the release. |
| `playback.markersInOverlay` | Shows the markers of a replay on the timeline of the overlay. |

Players download the pack when they open their first replay. Someone who declines cannot watch replays.

## Web viewer

The viewer is a web application. It shows reports about replays and the packets of a replay, and it edits metadata. The commands `/replay report`, `/replay inspect` and `/replay edit` create links to it. Without the viewer everything else works, and reports are stored as files.

1. Create a random token and start the `docker-compose.yml` of the release:

   ```
   openssl rand -base64 32
   RELAY_TOKEN=<token> docker compose up -d
   ```

   The viewer listens on `127.0.0.1:8080`, the store for reports on `127.0.0.1:8081`.

2. Put a proxy with a certificate in front of the viewer. Browsers only decrypt the contents over `https` or on `localhost`. The proxy has to forward WebSockets. With Caddy this is sufficient:

   ```
   replay.example.org {
       reverse_proxy 127.0.0.1:8080
   }
   ```

3. Write the token into `plugins/ReplayFramework/secrets/relay-token` and enter the addresses under [viewer and relay](configuration.md#viewer-and-relay) and [reports and inspector](configuration.md#reports-and-inspector).

If the store for reports is reachable from outside, block its paths `/metrics` and `/admin` in the proxy.

Contents are encrypted between the Minecraft server and the browser. The key is part of the link, so everyone who has the link can read them.

## Update and backup

Stop the server before an update and replace all files of the release together, including the agent and the viewer.

Back up the database and the store at the same time. A replay needs both. The store contains a file `store.json` that identifies it and has to be part of the backup.
