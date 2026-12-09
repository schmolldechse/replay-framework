# replay-viewer

The diagnostics viewer: a static web page that shows a replay report and a
playback session as charts and tables. It runs entirely in the browser;
files it opens are never uploaded. The [views](docs/views.md) and the
[styleguide](docs/styleguide.md) are described next to it, and
[diagnostics](../docs/diagnostics.md) describes what the server produces.

## What it opens

| Input | Made by | Views |
|---|---|---|
| report link `…/#/r/<id>?k=<key>` | `/replay report` or `/replay debug report` with the `BYTEBIN` publisher | those of the report |
| `.replayreport` file, with its key | the same commands with the `FILE` publisher | those of the report |
| `report.json` | `ReplayAnalyzer` and `ReplayReportCodec` in `replay-analysis` | Overview, Timeline, Segments, Packets |
| session report | `/replay debug dump` (`plugins/ReplayStudio/diagnostics/<session>.json`) | Playback |
| inspection link `…/#/i/<session>?k=<key>` | `/replay inspect`, while the server runs and the [relay](#relay) is on | [Packet inspector](docs/views.md#packet-inspector) |
| editor link `…/#/e/<id>?k=<key>` | `/replay edit`, while the server runs, the relay and the [editor](../docs/configuration.md#metadata-editor) are on | [Metadata editor](docs/views.md#metadata-editor) |

Drop files on the page, or use **Choose files**. **Open example** loads a
reference recording from `src/fixtures/`, with the player name and
the UUIDs replaced.

## Run it

```
docker compose up -d --build
```

starts the viewer on `127.0.0.1:8080` and a
[bytebin](https://github.com/lucko/bytebin) store on `127.0.0.1:8081`. Put
both behind a reverse proxy with https: browsers decrypt reports only on
https and `localhost`. Set `BYTEBIN_PUBLIC_URL` to the address of the store
as browsers reach it, and configure the Minecraft server under
[diagnostics](../docs/configuration.md#diagnostics-reports). Pin the
images to versions you have tested.

At the reverse proxy of the store, block `/metrics` and `/admin`: bytebin
serves its metrics without authentication, and the reports need neither
route. The server uploads with `POST /post`, the viewer fetches `GET /<id>`.

### Relay

The packet inspector and the metadata editor talk to the Minecraft server
through it. Set `RELAY_TOKEN` to a random secret of at least 16 characters, and the same
value as [`relay.token`](../docs/configuration.md#viewer-and-relay) on the
Minecraft servers, next to `viewerUrl`. The
viewer's server then relays between them and browsers under `/relay/`; the
reverse proxy has to pass WebSockets there. What passes is encrypted with a
key the relay never sees. `RELAY_MAX_SESSIONS` limits the sessions (100). See
[diagnostics](../docs/diagnostics.md#packet-inspector).

Without containers, `bun run build` writes a static site to `dist/` for any
web server, also below a path; add a `viewer-config.json` next to it:

```json
{ "bytebinUrl": "https://replay-store.example.org" }
```

## Develop

Requires [Bun](https://bun.sh) 1.3 or later; Node is not used.

```
bun install
bun run dev       # http://localhost:5173
bun run generate  # types and checks from the server's schemas
bun run check     # generated files up to date, svelte-check
bun test          # loading, decryption, analysis and the server
bun run build     # static site in dist/
```

The viewer is a SvelteKit app with the hash router, built by `adapter-static`
into one page: the address after `#` decides what it shows, and a key in it
never reaches a server. The build ends with `scripts/finish-page.ts`, which
names the files of that page relative to it and moves its start script into a
file, because the server of the container allows no inline scripts.

On Windows, SvelteKit's route analysis stops Bun, so build in the container
(`docker compose build`) or in WSL.

To work on the pages of a session without a Minecraft server, run
`bun run demo` beside `bun run dev`: it starts a relay on port 8787 with a
simulated inspector and editor and prints their links. The development server
passes `/relay/` on to it, or to `RELAY_URL`. The links to the built site
(`bun run build`) are served by the demo itself. The demo editor confirms a
saved change after eight seconds; `DEMO_CONFIRM` sets another time, and with
`0` you type `confirm`, `discard` or `conflict` in its terminal instead.

`bunfig.toml` installs only package versions that have been public for a
week, so a compromised release has time to be noticed and pulled.

## Layout

| Path | Content |
|---|---|
| `src/routes/`, `src/app.html` | the one page of the app and its frame; `App.svelte` reads the hash itself |
| `svelte.config.js`, `scripts/finish-page.ts` | the hash router and the static adapter; the step after the build |
| `src/lib/generated/` | types and checks generated from the server's schemas; do not edit |
| `src/lib/model.ts` | the document types the views use |
| `src/lib/load.ts`, `src/lib/validate.ts` | recognise and check a file; the first field missing or wrong is named |
| `src/lib/envelope.ts`, `src/lib/link.ts` | decrypt reports and follow report links |
| `src/lib/session/` | the browser's side of a session over the relay: link, encryption and client, whatever its protocol |
| `src/lib/inspect/` | the packet inspector's protocol and the logic of its view |
| `src/components/inspect/` | filter, packet list, packet detail, field tree and bytes of the inspector |
| `src/lib/edit/` | the editor's protocol, its form and the flow of saving and confirming |
| `src/components/edit/` | the fields, the open change and the history of the editor |
| `testing/` | the simulated server with a made-up inspector and editor, for the tests and `bun run demo` |
| `host/` | the web server of the container |
| `host/relay/` | the relay: sessions and forwarding, and their binding to Bun |
| `src/lib/analysis.ts` | totals per track kind, the stacked timeline, bursts, segment outliers, packet histograms |
| `src/lib/format.ts` | durations, sizes, counts and points in time |
| `src/components/` | logo, card, stat tile, sortable table, legend, status, drop zone |
| `src/views/` | one component per view |
| `src/app.css` | theme (light and dark) and the track colors |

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
Regenerate `src/fixtures/report.json` from a real replay when the report
changes, and replace player names and UUIDs before committing it.
