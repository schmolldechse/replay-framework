# Contributing

## Build

You need Java 26. The build downloads everything else, including the servers for the tests.

| Command | Result |
|---|---|
| `./gradlew build` | compiles all modules and runs all tests |
| `./gradlew release` | puts the files of a release into `build/release/` |
| `./gradlew :replay-core:test` | runs the tests of one module |

The tests start PostgreSQL, S3 and SFTP themselves. PostgreSQL refuses to run as root. A skipped test fails the build.

The web viewer is built with [Bun](https://bun.sh) 1.5 in `replay-viewer`:

```
bun install --frozen-lockfile
bun run check
bun test
bun run lint
bun run build
```

`bun run dev` starts it for development. `bun run demo` adds a simulated Minecraft server for the inspector and the editor.

## Try it on a server

`./gradlew :replay-runtime-paper:runServer` starts a Paper server with the framework in `replay-runtime-paper/run`. `-PminecraftVersion=26.3` selects the version. The server needs a PostgreSQL database and a configuration as described in [Installation](docs/installation.md).

For Replay Studio copy its JAR into `run/plugins`. A build that is not a release has no published resource pack. Serve `replay-studio-resource-pack/build/libs/*.zip` over HTTP on your machine and enter the address as `resourcePack.url` in `run/plugins/ReplayStudio/config.json`.

## Commits and pull requests

Commit messages follow [Conventional Commits](https://www.conventionalcommits.org):

```
fix(playback): keep the boss bar after a seek

Why the change is needed and what it does.
```

- Types are `feat`, `fix`, `docs`, `refactor`, `perf`, `test`, `build`, `ci` and `chore`. The scope is the module or area.
- A change that breaks the API, the configuration or the replay format gets a `!` after the type and a `BREAKING CHANGE:` paragraph.
- Every commit builds and passes the tests.
- Pull requests are merged as one commit. Their title becomes its message and an entry in the changelog.
- Documentation changes together with the behavior it describes.

By contributing you agree that your contribution is licensed under the [Apache License 2.0](LICENSE).

## Rules for lasting data

**Replay format.** After the first release, a version of the format that was released stays readable. New data is added as an optional feature that older versions ignore. `replay-format/src/testFixtures/resources/golden` contains small replays from real servers. The tests read them, and after the first release they are never changed or removed.

**Database.** A released migration is never changed. Within a major version, migrations only add, because servers with different versions can share a database.

**Configuration.** A new setting has a default. The tests compare the examples in [Configuration](docs/configuration.md) with the code.

## Support a new Minecraft version

1. Copy the module of the previous version to `replay-adapter/paper-<version>`. Set the Paper version in `gradle/libs.versions.toml` and the name of the adapter in its `NmsAdapterVersion`.
2. Add the module to `settings.gradle.kts`, to both version lists in `replay-runtime-paper/build.gradle.kts`, and as the newest version to `replay-adapter/paper-nms/build.gradle.kts`.
3. Add the version of Paper and MockBukkit to the tests in `replay-studio/build.gradle.kts`.
4. Compile. Change the packet classes that no longer fit. If shared code differs, add a method to `MinecraftAccess`.
5. Run the tests. They name new and removed packets, new registries and server methods the agent does not find.
6. Enter the changed packet classes in `packet-differences.txt`. The test prints the lines.
7. Record a small replay on the version and add it to the golden replays.

A hotfix of a supported version needs no new adapter. When it changes the network protocol, run the tests of the adapter against it with `-Ppaper263=<paper build>`. If `GameRegistriesTest` reports no changed numbers for blocks, items, entities, particles, sounds or effects, add the hotfix to `NmsAdapterVersion`. Older replays then play on it.

## Releases

[Release Please](https://github.com/googleapis/release-please) collects the commits on `master` in a pull request with the next version and the changelog. Merging it creates the tag and publishes the release. The version in `gradle.properties` is never changed by hand.
