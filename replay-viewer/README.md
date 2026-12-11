# replay-viewer

The diagnostics viewer: a web app that shows a replay report and a playback
session as charts and tables. SvelteKit 3 with Svelte 5, run by Bun. Files it
opens are never uploaded. The [views](docs/views.md) and the
[styleguide](docs/styleguide.md) are described next to it, and
[diagnostics](../docs/diagnostics.md) describes what the server produces.

## What it opens

| Input                                        | Made by                                                                                                            | Views                                              |
| -------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------- |
| report link `/report/<id>#k=<key>`           | `/replay report` or `/replay debug report` with the `BYTEBIN` publisher                                            | those of the report                                |
| `.replayreport` file, with its key           | the same commands with the `FILE` publisher                                                                        | those of the report                                |
| `report.json`                                | `ReplayAnalyzer` and `ReplayReportCodec` in `replay-analysis`                                                      | Overview, Timeline, Segments, Packets              |
| session report                               | `/replay debug dump` (`plugins/ReplayStudio/diagnostics/<session>.json`)                                           | Playback                                           |
| inspection link `/inspect/<session>#k=<key>` | `/replay inspect`, while the server runs and the [relay](#relay) is on                                             | [Packet inspector](docs/views.md#packet-inspector) |
| editor link `/edit/<session>#k=<key>`        | `/replay edit`, while the server runs, the relay and the [editor](../docs/configuration.md#metadata-editor) are on | [Metadata editor](docs/views.md#metadata-editor)   |

Drop files on the page, or use **Choose files**. **Open example** loads a
reference recording from `src/lib/fixtures/`, with the player name and the
UUIDs replaced. Files opened this way live in the browser only; reloading the
page closes them.

## Addresses

| Address                                                 | Shows                                         |
| ------------------------------------------------------- | --------------------------------------------- |
| `/`                                                     | the start page: drop files here               |
| `/files`, `/files/<view>`                               | the views of the files opened in this browser |
| `/report/<id>#k=<key>`                                  | the overview of a stored report               |
| `/report/<id>/<view>#k=<key>`                           | its other views                               |
| `/inspect/<session>#k=<key>`, `/edit/<session>#k=<key>` | a live session                                |
| `/healthz`                                              | `ok`, for health checks                       |

The key is in the fragment, which a browser never sends to a server, so it
reaches neither the viewer nor the store. An address whose id has the wrong
shape is a 404 before any code runs (`src/params.ts`). Pages that read a key
run in the browser only (`ssr = false`).

## Architecture

```
browser ──▶ proxy ─┬─ /relay/*  ──▶ relay    ◀── Minecraft servers (wss, token)
                   └─ everything ──▶ viewer ──▶ bytebin
```

- **One origin for the browser.** The proxy passes `/relay/` to the relay and
  everything else to the viewer, so the content security policy allows
  connections to the viewer's own origin only (`vite.config.ts`).
- **Reports** are stored encrypted in a [bytebin](https://github.com/lucko/bytebin)
  store. The viewer's server fetches them with the remote function
  `getReport` (`src/lib/reports/reports.remote.ts`) and passes the bytes on;
  the browser decrypts with the key of the link. The store needs no CORS
  settings and its address never reaches a browser.
- **The relay** joins Minecraft servers with the browsers that open an
  inspection or editor session. It needs WebSockets, which SvelteKit and its
  Bun adapter do not offer, so it is a process of its own (`relay/`), small
  enough to run beside the viewer. What passes is encrypted with a key the
  relay never sees.

SvelteKit's remote functions and `await` in components are experimental; both
are switched on in `vite.config.ts`. The viewer uses them for fetching a
report and nowhere else.

## Run it

```
RELAY_TOKEN=<random secret> docker compose up -d --build
```

starts the viewer, the relay, a bytebin store and a [Caddy](https://caddyserver.com)
proxy on `127.0.0.1:8080`. The store is on `127.0.0.1:8081`, where the
Minecraft server uploads to it. Browsers decrypt reports only on https and
`localhost`: for other machines set `SITE_ADDRESS` to a domain, which Caddy
serves with a certificate, or put your own proxy in front. Configure the
Minecraft server under
[diagnostics](../docs/configuration.md#diagnostics-reports) and
[viewer and relay](../docs/configuration.md#viewer-and-relay). Pin the images to
versions you have tested.

At the proxy of the store, block `/metrics` and `/admin`: bytebin serves its
metrics without authentication, and the reports need neither route. The
Minecraft server uploads with `POST /post`.

The Dockerfile has two targets, `viewer` and `relay`, both on the distroless
Bun image as a non-root user with a health check.

| Variable             | Service       | Meaning                                                                                                                                                    |
| -------------------- | ------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `BYTEBIN_URL`        | viewer        | the store, as the viewer reaches it, `http` or `https` without credentials, query or fragment. Empty leaves reports off. An invalid value stops the start. |
| `HOST`, `PORT`       | viewer, relay | where to listen (`0.0.0.0`; `3000` and `8787`)                                                                                                             |
| `RELAY_TOKEN`        | relay         | the shared secret of the Minecraft servers, at least 16 characters, also [`relay.token`](../docs/configuration.md#viewer-and-relay) there                  |
| `RELAY_MAX_SESSIONS` | relay         | most sessions at once (100)                                                                                                                                |

The viewer's variables are declared in `src/env.ts`.

## Develop

Requires [Bun](https://bun.sh) 1.4 or later; Node is not used.

```
bun install
bun run dev       # http://localhost:5173
bun run generate  # types and checks from the server's schemas
bun run check     # generated files up to date, svelte-kit sync, svelte-check
bun run format    # Prettier
bun test          # loading, decryption, analysis, the store and the relay
bun run build     # build/
bun run start     # runs build/ on port 3000
bun run relay     # the relay, with RELAY_TOKEN set
```

To work on the pages of a session without a Minecraft server, run
`bun run demo` beside `bun run dev`: it starts a relay on port 8787 with a
simulated inspector and editor and prints their links. The development server
passes `/relay/` on to it, or to `RELAY_URL`. The demo editor confirms a saved
change after eight seconds; `DEMO_CONFIRM` sets another time, and with `0` you
type `confirm`, `discard` or `conflict` in its terminal instead.

`#lib/<file>.ts` imports from `src/lib`; it is declared in `package.json`.
`bunfig.toml` installs only package versions that have been public for a week,
so a compromised release has time to be noticed and pulled.

## Layout

| Path                                       | Content                                                                                                                                            |
| ------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| `src/routes/`                              | the addresses above; `+layout.svelte` loads the styles. `(legacy)/` holds the pages not yet rebuilt, with their header, drop target and key prompt |
| `src/params.ts`                            | matchers of the route parameters                                                                                                                   |
| `src/env.ts`, `src/hooks.server.ts`        | environment variables; headers of every response                                                                                                   |
| `src/lib/generated/`                       | types and checks generated from the server's schemas; do not edit                                                                                  |
| `src/lib/model.ts`                         | the document types the views use                                                                                                                   |
| `src/lib/load.ts`, `src/lib/validate.ts`   | recognise and check a file; the first field missing or wrong is named                                                                              |
| `src/lib/envelope.ts`, `src/lib/link.ts`   | decrypt reports; read the parts of a link                                                                                                          |
| `src/lib/reports/`, `src/lib/server/`      | fetching a stored report; the store, server-only                                                                                                   |
| `src/lib/workspace.svelte.ts`              | the files opened in this browser                                                                                                                   |
| `src/lib/session/`                         | the browser's side of a session over the relay: link, encryption and client, whatever its protocol                                                 |
| `src/lib/inspect/`, `src/lib/edit/`        | the protocols of the inspector and the editor, and the logic of their views                                                                        |
| `src/lib/components/brand/`                | the logo and the identity: logo, wordmark and area                                                                                                 |
| `src/lib/components/report/`               | the frame of the views of a report                                                                                                                 |
| `src/lib/components/shell/`                | the frame of the pages: header, views, content and errors                                                                                          |
| `src/lib/components/start/`                | the parts of the start page: the key of an encrypted report                                                                                        |
| `src/lib/components/ui/`                   | the reusable components, each with its stories in `src/stories/`                                                                                   |
| `src/lib/legacy/`                          | components and views of the pages not yet rebuilt; nothing new imports them                                                                        |
| `src/lib/views/`                           | the list of views and what each one shows                                                                                                          |
| `src/lib/analysis.ts`, `src/lib/format.ts` | totals, stacked timeline, bursts and outliers; durations, sizes and counts                                                                         |
| `src/app.css`                              | the tokens of the dark theme, Tailwind and the base styles                                                                                         |
| `src/styles/`                              | adjustments to the chart library                                                                                                                   |
| `relay/`                                   | the relay: sessions and forwarding, their binding to Bun, and the service                                                                          |
| `testing/`                                 | the simulated server with a made-up inspector and editor, for the tests and `bun run demo`                                                         |

The track colors keep this order everywhere: `GLOBAL` blue, `WORLD` orange,
`STATE` aqua, `BLOCK_STATE` yellow. A status (healthy, warning, stall,
failure) always shows its icon and a label.

## When a document changes

Change the Java record and the schema in
`resources/schema/` of its module (`replay-analysis` for reports,
`replay-core` for the inspector and the editor); the Java tests fail until
both agree. Then run `bun run generate` and use the new field. A change that
breaks readers raises the document's `schema`; `SUPPORTED_SCHEMA` in
`src/lib/load.ts` moves with it once the viewer reads the new version.
Regenerate `src/lib/fixtures/report.json` from a real replay when the report
changes, and replace player names and UUIDs before committing it.
