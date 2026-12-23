# Configuration

The Paper runtime reads `plugins/ReplayFramework/config.json`. If the file is
missing, it creates a formatted template with one store in a directory during
bootstrap. An existing file is only read, never rewritten. The loader validates
the complete JSON shape, rejects unknown fields, requires positive durations and
limits, and resolves filesystem paths relative to the runtime plugin data
directory.

A file with mistakes stops the start and lists every problem at once, each with
its path, so it can be fixed in one go:

```
config.json has 2 problems:
- postgresql.maximumPoolSize: expected integer, got string
- recording.maxSegmentDuration: must be positive
```

Names such as `local` or `FILE` may be written in any case.

`_version` is the version of the file's layout. The server manages it: it
writes `1` into a new file and reads a file without it as version 1. Do not
change it by hand. A server refuses a file of a newer version than it knows,
so a downgrade cannot misread settings. When a future layout changes, the
server reads the old one as before; it still does not rewrite your file.

Do not use absolute paths or paths that escape the plugin directory. The
runtime rejects them, and it also rejects symbolic links for sensitive local
and playback paths.

## Secrets

A password or token never stands in `config.json`. The file names where it is
kept, so it can be shown, shared and backed up without giving anything away:

| Value | Where the secret is |
|---|---|
| `{ "file": "secrets/postgresql-password" }` | in a file below `plugins/ReplayFramework/`. The line break at its end does not count. |
| `{ "env": "REPLAY_DB_PASSWORD" }` | in an environment variable of the server |

This holds for `postgresql.password`, `relay.token` and the `password` and
`privateKeyPassphrase` of an SFTP store. S3 takes its credentials from the
environment by itself ([Amazon S3](#amazon-s3-s3)). `{}` means that there is
none, where a secret is optional.

The server reads every secret when it starts. One that is missing or empty is
listed with the other mistakes of the file. Let only the user of the server
read the files, for example with `chmod 600`. A secret that Docker or
Kubernetes mounts works as a file too; mount it below the plugin directory.

## PostgreSQL

PostgreSQL is mandatory. Version 19 is recommended; the framework is not tested
with older ones. Configure a database and credential under `postgresql`:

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

`maximumPoolSize` is the only limit on how many database operations run at
once. An operation that finds every connection in use waits for one, for at
most `connectionTimeout`.

`socketTimeout` ends a database call the server does not answer, and
`statementTimeout` makes the database stop a statement that runs too long;
both apply to every connection of the pool. A recording lease is renewed every
ten seconds and is valid for thirty, so a renewal that fails or times out is
repeated until the lease would have expired; only then the recording fails
with `DATABASE_ERROR`. Keep `socketTimeout` below the lease term of 30 seconds.

Durations use ISO-8601 syntax, for example `PT10S` or `PT5M`. The generated file
expects the password in `secrets/postgresql-password`; create that file before
the first start, or name another [place](#secrets). A `jdbcUrl` with a password
in its parameters is refused.

The framework keeps its tables in the schema `replay_framework`. Servers that
share a database need the same major version of the plugin.

## Stores

A store is one place that holds replays: a directory, a prefix in an S3 bucket
or a path on an SFTP server. `storage.stores` lists the stores of this server
by a name of your choice, and `storage.active` names the one that receives new
recordings. `type` selects the kind of store: `local`, `s3` or `sftp`.

```json
{
  "storage": {
    "active": "main",
    "stores": {
      "main": {
        "type": "local",
        "root": "replay-storage"
      }
    }
  }
}
```

### How a replay is found again

Every store carries its own identity in `store.json`, which the runtime writes
before the first replay goes into it. PostgreSQL records that identity with
each replay, not the name and not the settings. A replay is played, reported on
and deleted in the store that holds it, whichever store is active by then.

| What you do | What happens |
|---|---|
| Make another store active | New recordings go there. Keep the old store in the list, and its replays stay playable and can be deleted. |
| Rename a store in the configuration | Nothing. |
| Move a store, also to another kind of storage | Copy everything including `store.json` and change the settings of the store; its replays are found at the new place. Remove the old copy or take it out of the list: two stores with one identity are refused. |
| Take a store out of the list | Its replays stay in the catalog. They are listed as not playable, and deleting one is refused and changes nothing. |
| Start with an empty directory, for example because a disk is not mounted | The directory counts as another store. Nothing is deleted or reported as damaged. |
| A store cannot be reached for a while | Its replays are listed as not playable now, and deleting one is refused and changes nothing. Both work again seconds after the store answers. Recordings that end meanwhile wait and are published later. |
| Let several servers share one PostgreSQL database | Each server plays and deletes the replays in the stores it lists. Servers that list the same bucket or SFTP path share its replays. |

Do not edit or delete `store.json`, and include it in backups. When a store is
lost for good, its catalog entries can still be deleted: list a store that
contains nothing but a `store.json` with the old identity, which the reason of
an unplayable replay names.

### Directory (`local`)

`root` is relative to `plugins/ReplayFramework/` and defaults to
`replay-storage`. Keep it on durable storage with enough room for replay
artifacts and operational backups. A new store needs a file system with hard
links, which FAT and exFAT do not have.

### Amazon S3 (`s3`)

```json
{
  "type": "s3",
  "bucket": "my-replays",
  "prefix": "production",
  "region": "eu-central-1",
  "credentialProvider": "DEFAULT_CHAIN",
  "maxAttempts": 3,
  "baseBackoff": "PT0.1S",
  "maxBackoff": "PT2S"
}
```

Only `bucket` is required. Optional fields besides those shown are
`endpointOverride`, `pathStyleAccessEnabled`, and `profileName`. The default
credential provider is `DEFAULT_CHAIN`; prefer the host's IAM role or an
external credential chain over static secrets in the configuration file. Use a
restrictive bucket policy scoped to the chosen prefix.

### SFTP (`sftp`)

```json
{
  "type": "sftp",
  "host": "storage.example.net",
  "port": 22,
  "username": "replay",
  "basePath": "/srv/replays",
  "knownHostsFile": "ssh/known_hosts",
  "authentication": "PRIVATE_KEY",
  "privateKeyFile": "ssh/id_ed25519",
  "poolSize": 4
}
```

`host`, `username`, `basePath` and `knownHostsFile` are required.
`authentication` is `SSH_AGENT` (the default), `PRIVATE_KEY` or `PASSWORD`.
Keep `knownHostsFile` populated and use a verified host key. `privateKeyFile`
and `knownHostsFile` are relative to the plugin directory. `password`, for
`PASSWORD`, and `privateKeyPassphrase`, for a key that has one, are
[secrets](#secrets). The further fields are `acquireTimeout`, `connectTimeout`,
`operationTimeout`, `closeTimeout`, `maxAttempts`, `baseBackoff` and
`maxBackoff`.

## Recording resources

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

The workspace holds transient recording and publication work. `maxSegmentBytes`
is the required structural segment limit. `maxSegmentDuration` rotates long
segments; `checkpointInterval` controls default seek checkpoints;
`checkpointTickBudget` is how long checkpoints of all recordings together may
use of one server tick (see [checkpoints](recording.md#checkpoints)); and
`maxQueueBytes` protects the capture pipeline and must hold what a recording
captures during one [checkpoint window](recording.md#checkpoints). A stage of 48
entities that each moved every tick filled the queue with about 1 MB per
second of window; the default of 32 MiB holds that for about 30 s, a window of
10,000 chunks of two recordings lasts about 8 s at the default tick budget.
Raise `maxQueueBytes` when a server captures more per second than that, or
lower `checkpointTickBudget` only together with it, because a smaller budget
lengthens the window. Segment limits apply to each
[track](recording-tracks.md) of a recording separately. The runtime exposes
these values through `framework.defaults()` so plugin requests can begin from
the server operator's chosen limits.

A published recording's workspace is deleted as soon as the replay reaches
`AVAILABLE`. A failed recording keeps its workspace for `keepFailedWork`
(default seven days) for inspection; after that, the maintenance pass removes
it. The catalog entry of a failed recording stays until somebody deletes it.
A workspace the catalog does not know is removed after one hour, unless it holds
a complete recording that was never published; that one stays, and the log says
where ([workspaces and recovery](recording.md#workspaces-and-recovery)).

A sealed recording whose storage or database is unreachable is published
again until it succeeds, for at most `publishRetryWindow` (default 24 hours)
from the first failed attempt. It stays `FINALIZING` meanwhile, and a server
that restarts continues the publication from the workspace. Only when the
window ends is the recording `FAILED`. The startup maintenance marks
recordings whose leases expired during a crash as `FAILED` with `SERVER_CRASH`
and releases their leases; a `FINALIZING` recording is left alone for the
retry window, so its sealed workspace can still be published. See
[workspaces and recovery](recording.md#workspaces-and-recovery).

Observer behavior, such as the companion grace period and the eye budgets, is
not part of `config.json`. It is set per recording through
`RecordingOptions.observers(...)`; see
[options and budgets](virtual-observer.md#options-and-budgets).

## Playback resources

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
    "diskBudgetBytes": 2147483648,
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

These settings set the defaults for session-local `PlaybackBufferOptions`.
Cache limits should account for simultaneous viewers and remote-storage
latency. The disk cache may improve repeated reads, while the memory budget
limits the decoded frames of one playback session, shared by all its tracks.
Size it for the densest part of your replays: a segment with a million frames
takes about 100 MiB, and smooth playback through a burst holds the current and
the next segment. Set `maxParallelFetches` conservatively for
the stores and server I/O capacity.

`cacheMaxBytes` is the budget of the segment cache on the disk. The cache takes
its contents from `cacheRoot` when the server starts: it removes download
leftovers and files that are not segments, and evicts the least recently used
segments until the budget holds. The segments of a deleted replay are removed
with it. The folder belongs to one server; do not share
it between servers or put other files in it.

`maximumOutboundDelay` bounds how far a viewer's connection may fall behind
the timeline. Replay packets wait in the viewer's outbound queue while the
connection does not accept more; when the oldest of them waited longer than
this, the playback buffers until the viewer received everything and then
resumes. A smaller value keeps a slow viewer closer to the timeline but
buffers more often; a larger one rides out short network hiccups without
pausing.

`diagnostics` is optional; every value has the default shown. It sets the
thresholds of the [stall monitor](diagnostics.md#stall-monitor): a stall for
data or for the viewer's connection, a segment load or a reload after
eviction beyond its threshold is raised as
a `PlaybackDiagnostic` event. Nothing is logged unless you ask for it: with
`logAlerts` every such event is also logged as a warning, which on a slow
disk can be several lines a second, and with `logOnClose` a one-line summary
of the session's measurements is logged when it closes. Turn them on while
you look for a cause and off again afterwards.

## Viewer and relay

```json
"viewerUrl": "",
"relay": {
  "url": "",
  "token": {}
}
```

Both are optional. They connect the server to a self-hosted
[viewer](../replay-viewer/README.md).

| Value | Meaning |
|---|---|
| `viewerUrl` | Address of the viewer as browsers reach it, without credentials, query or fragment. Links in chat open it, and report files are shown with it. It is `https`: browsers decrypt nowhere else, except on the machine they run on, so `http` is accepted for `localhost` only. |
| `relay.token` | The [secret](#secrets) that is also the `RELAY_TOKEN` of the viewer's [relay](diagnostics.md#relay), at least 16 characters, best generated at random. With it and `viewerUrl`, the server can open sessions for browsers. The server proves that it has the token and never sends it. |
| `relay.url` | Address of the viewer as the Minecraft server reaches it, if that differs from `viewerUrl`; `http`, `https`, `ws` or `wss`. Over `http` neither the token nor any content can be read on the way, but use it only inside your own network. |

## Metadata editor

```json
"editor": {
  "enabled": false,
  "idleTimeout": "PT30M"
}
```

The section and every value in it are optional.

| Value | Meaning |
|---|---|
| `enabled` | Allows [editing metadata from a browser](diagnostics.md#editing-from-the-viewer). It also needs the [relay](#viewer-and-relay). |
| `idleTimeout` | How long connected browsers may ask for nothing before a session ends. |

## Diagnostics reports

```json
"diagnostics": {
  "publisher": "FILE",
  "bytebinUrl": "",
  "inspector": {
    "enabled": false,
    "idleTimeout": "PT30M"
  }
}
```

The section and every value in it are optional. It decides where
[diagnostics reports](diagnostics.md#report-links) are published.

| Value | Meaning |
|---|---|
| `publisher` | `FILE` writes encrypted report files to `diagnostics-reports/<replayId>/` in the plugin directory; nothing leaves the server. `BYTEBIN` uploads them to a bytebin store. |
| `bytebinUrl` | Address of the bytebin store as the Minecraft server reaches it; required for `BYTEBIN`, as is [`viewerUrl`](#viewer-and-relay), which the chat link opens. The viewer has its own setting for the address browsers use. |
| `inspector.enabled` | Allows the [packet inspector](diagnostics.md#packet-inspector) to open replays. Off by default: packet contents include chat, inventories, UUIDs and skins. `/replay inspect` also needs the [relay](#viewer-and-relay). |
| `inspector.idleTimeout` | How long connected browsers may ask for nothing before a session ends. |

Addresses are `http` or `https`, without credentials, query or fragment.
Report files lie in one folder per replay and are deleted with the replay. Copy
one elsewhere to keep it longer.

## Shutdown

```json
{
  "shutdown": {
    "timeout": "PT30S"
  }
}
```

On server shutdown, the runtime stops admitting recordings, attempts clean
finalization, closes playback sessions, and releases leases. If finalization
outlives the timeout, recordings that are still being written are failed rather
than treated as available. A recording that is sealed and still publishing is
not failed: its workspace and catalog row stay, and the next start continues
the publication.

## Operational guidance

- Back up PostgreSQL and the stores together; a catalog entry without
  its artifact, or an orphaned artifact, is not a usable replay backup.
- Monitor available disk space for local stores, recording workspaces, and the
  playback cache.
- Treat the stores as part of replay durability. A completed
  `AVAILABLE` recording has passed publication and integrity checks, but later
  external deletion or credential changes can still make it unreadable.
- Change configuration while the runtime is stopped, then restart Paper. The
  runtime owns configuration loading during bootstrap.
- Replays are compressed with the native library of zstd-jni. From Java 24 on,
  the JVM warns when it is loaded without permission, and a later version will
  refuse it. Start Paper with `--enable-native-access=ALL-UNNAMED`.

