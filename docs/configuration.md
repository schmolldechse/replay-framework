# Configuration

The framework reads `plugins/ReplayFramework/config.json` when the server starts. The file only has to contain the database connection and the stores, as shown in [Installation](installation.md#3-enter-the-connection). Everything else on this page is optional, and the examples show the defaults.

- An unknown or misspelled setting prevents the start. The log lists all mistakes at once.
- Durations use the ISO-8601 format: `PT30S` is 30 seconds, `PT5M` is 5 minutes, `PT24H` is 24 hours.
- Paths are relative to `plugins/ReplayFramework/` and must not leave this directory.
- `_version` is the version of the file format. The framework sets it when it creates the file.

## Secrets

Passwords and tokens are never written into `config.json`. The file contains the place where a secret is stored:

| Value | Place |
|---|---|
| `{ "file": "secrets/postgresql-password" }` | a file below `plugins/ReplayFramework/` that contains only the secret |
| `{ "env": "REPLAY_DB_PASSWORD" }` | an environment variable of the server |
| `{}` | no secret, where it is optional |

## PostgreSQL

```json
{
  "postgresql": {
    "jdbcUrl": "jdbc:postgresql://127.0.0.1:5432/replay",
    "username": "replay",
    "password": { "file": "secrets/postgresql-password" },
    "minimumIdle": 1,
    "maximumPoolSize": 8,
    "connectionTimeout": "PT10S",
    "validationTimeout": "PT5S",
    "idleTimeout": "PT5M",
    "maxLifetime": "PT30M",
    "socketTimeout": "PT30S",
    "statementTimeout": "PT20S"
  }
}
```

| Setting | Meaning |
|---|---|
| `jdbcUrl`, `username`, `password` | The connection. A password inside `jdbcUrl` is refused. |
| `minimumIdle`, `maximumPoolSize` | Number of connections that are kept open, and the maximum. |
| `connectionTimeout` | How long an operation waits for a free connection. |
| `validationTimeout` | How long the check of an existing connection may take. |
| `idleTimeout`, `maxLifetime` | When unused and old connections are closed. |
| `socketTimeout` | When the framework gives up on a database that does not answer. Keep it at 30 seconds or less. A running recording has to renew its reservation in the database within 30 seconds, otherwise it fails. |
| `statementTimeout` | When PostgreSQL cancels a statement. |

Several servers can share one database. They need the same major version of the framework.

## Stores

A store is a place for replay files. `stores` lists all stores of the server under names of your choice, and `active` selects the one for new recordings.

```json
{
  "storage": {
    "active": "main",
    "stores": {
      "main": { "type": "local", "root": "replay-storage" }
    }
  }
}
```

The database remembers for every replay in which store it is. To move new recordings to another store, add it, change `active` and keep the old store in the list. Its replays stay playable. A store that is missing from the list or cannot be reached makes its replays unavailable until it is back. Nothing is deleted.

A store identifies itself by the file `store.json` in it. To move a store, copy everything including this file and change its settings. Two stores with the same `store.json` are refused.

### Local directory

```json
{
  "type": "local",
  "root": "replay-storage"
}
```

The file system has to support hard links. FAT and exFAT do not.

### Amazon S3

```json
{
  "type": "s3",
  "bucket": "my-replays",
  "prefix": "",
  "region": "eu-central-1",
  "endpointOverride": "",
  "pathStyleAccessEnabled": false,
  "credentialProvider": "DEFAULT_CHAIN",
  "profileName": "",
  "maxAttempts": 3,
  "baseBackoff": "PT0.1S",
  "maxBackoff": "PT2S"
}
```

| Setting | Meaning |
|---|---|
| `bucket`, `prefix`, `region` | Where the replays are stored. Only `bucket` is required. |
| `endpointOverride`, `pathStyleAccessEnabled` | For services that are compatible with S3, such as MinIO. |
| `credentialProvider`, `profileName` | Where the credentials come from. `DEFAULT_CHAIN` uses the environment, the AWS configuration files or the role of the machine. |
| `maxAttempts`, `baseBackoff`, `maxBackoff` | Number of attempts for a request, and the first and longest pause between them. |

### SFTP

```json
{
  "type": "sftp",
  "host": "storage.example.net",
  "port": 22,
  "username": "replay",
  "basePath": "/srv/replays",
  "knownHostsFile": "ssh/known_hosts",
  "authentication": "SSH_AGENT",
  "privateKeyFile": "",
  "privateKeyPassphrase": {},
  "password": {},
  "poolSize": 4,
  "acquireTimeout": "PT5S",
  "connectTimeout": "PT10S",
  "operationTimeout": "PT30S",
  "closeTimeout": "PT10S",
  "maxAttempts": 3,
  "baseBackoff": "PT0.1S",
  "maxBackoff": "PT2S"
}
```

| Setting | Meaning |
|---|---|
| `host`, `username`, `basePath`, `knownHostsFile` | The server and the directory. All four are required. The host key has to be in `knownHostsFile`. |
| `authentication` | `SSH_AGENT`, `PRIVATE_KEY` or `PASSWORD`. |
| `privateKeyFile`, `privateKeyPassphrase` | The key for `PRIVATE_KEY`, and its passphrase if it has one. |
| `password` | The password for `PASSWORD`. |
| `poolSize`, `acquireTimeout` | Number of connections, and how long an operation waits for a free one. |
| `connectTimeout`, `operationTimeout`, `closeTimeout` | Time limits for connecting, for one operation and for disconnecting. |
| `maxAttempts`, `baseBackoff`, `maxBackoff` | As for S3. |

## Recording

```json
{
  "recording": {
    "workspaceRoot": "replay-work",
    "maxSegmentBytes": 67108864,
    "maxSegmentDuration": "PT30S",
    "checkpointInterval": "PT30S",
    "checkpointTickBudget": "PT0.002S",
    "maxQueueBytes": 33554432,
    "keepFailedWork": "PT168H",
    "publishRetryWindow": "PT24H"
  }
}
```

| Setting | Meaning |
|---|---|
| `workspaceRoot` | Directory for running recordings. A recording moves to the store when it ends. |
| `maxSegmentBytes`, `maxSegmentDuration` | When a file of the recording is closed and the next one begins. Smaller files load faster, larger ones compress better. |
| `checkpointInterval` | Time between two complete states of the recorded area. A seek starts from the state before its target, so a shorter interval makes seeking faster and replays larger. |
| `checkpointTickBudget` | Time per server tick that all recordings together may use to read chunks for a checkpoint. A smaller value protects the tick rate, but a checkpoint then takes longer. |
| `maxQueueBytes` | Memory for packets that wait to be written, per recording. It has to hold everything that is recorded while a checkpoint is taken. When it is full, the recording fails with `QUEUE_OVERFLOW`. Increase it for very large or busy areas. |
| `keepFailedWork` | How long the files of a failed recording are kept for examination. |
| `publishRetryWindow` | How long the framework tries to store a finished recording when the store or the database cannot be reached. A restart of the server continues the attempts. |

Example for `maxQueueBytes`: 48 entities that all move in every tick fill about 1 MB per second. The default holds 30 seconds of that.

## Playback

```json
{
  "playback": {
    "workDirectory": "playback-work",
    "cacheRoot": "playback-cache",
    "cacheMaxBytes": 2147483648,
    "preloadAhead": "PT30S",
    "retainBehind": "PT30S",
    "minimumResumeBuffer": "PT3S",
    "maximumOutboundDelay": "PT1S",
    "memoryBudgetBytes": 536870912,
    "maxParallelFetches": 4,
    "diagnostics": {
      "stallThreshold": "PT1S",
      "slowLoadThreshold": "PT0.25S",
      "reloadWindow": "PT5S",
      "logAlerts": false,
      "logOnClose": false
    }
  }
}
```

| Setting | Meaning |
|---|---|
| `workDirectory` | Directory for temporary files. |
| `cacheRoot`, `cacheMaxBytes` | Directory and size of the cache for replay files on the disk. It belongs to one server and must not be shared. The files that were not used for the longest time are removed first. |
| `preloadAhead`, `retainBehind` | How much of the replay is loaded before and kept after the current position. |
| `minimumResumeBuffer` | How much has to be loaded before a playback continues after a seek or an interruption. |
| `maximumOutboundDelay` | How far the connection of a viewer may fall behind before the playback waits for it. |
| `memoryBudgetBytes` | Memory for the loaded parts of one playback. A segment with a million packets needs about 100 MB. |
| `maxParallelFetches` | Number of files that one playback loads at the same time. |
| `diagnostics.stallThreshold`, `slowLoadThreshold`, `reloadWindow` | From when an interruption, a slow file or repeated loading is reported to plugins as an event. |
| `diagnostics.logAlerts`, `logOnClose` | Also writes these reports, and a summary at the end of a playback, to the log. |

## Viewer and relay

```json
{
  "viewerUrl": "",
  "relay": {
    "url": "",
    "token": {}
  }
}
```

| Setting | Meaning |
|---|---|
| `viewerUrl` | Address of the [web viewer](installation.md#web-viewer) for browsers. It has to begin with `https`, except on `localhost`. |
| `relay.token` | The same secret as `RELAY_TOKEN` of the viewer, at least 16 characters. The packet inspector and the metadata editor need it. |
| `relay.url` | Address of the viewer for the Minecraft server, if it differs from `viewerUrl`. |

## Reports and inspector

```json
{
  "diagnostics": {
    "publisher": "FILE",
    "bytebinUrl": "",
    "inspector": {
      "enabled": false,
      "idleTimeout": "PT30M"
    }
  }
}
```

| Setting | Meaning |
|---|---|
| `publisher` | `FILE` stores reports encrypted in `diagnostics-reports/`. `BYTEBIN` uploads them to the store of the web viewer, so that a link opens them. |
| `bytebinUrl` | Address of this store for the Minecraft server. Required for `BYTEBIN`, together with `viewerUrl`. |
| `inspector.enabled` | Allows `/replay inspect`. It is off by default because the packets contain chat, inventories, UUIDs and skins. |
| `inspector.idleTimeout` | When a session ends that no browser uses any more. |

## Metadata editor

```json
{
  "editor": {
    "enabled": false,
    "idleTimeout": "PT30M"
  }
}
```

`enabled` allows `/replay edit`. A change from the browser only takes effect after the player has confirmed it in the game.

## Shutdown

```json
{
  "shutdown": {
    "timeout": "PT30S"
  }
}
```

When the server stops, running recordings are finished and stay playable. `timeout` limits how long this may take. A recording that is not finished by then fails. One that only has to be moved to its store continues after the next start.
