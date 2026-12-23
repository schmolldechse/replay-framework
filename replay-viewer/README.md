# replay-viewer

The diagnostics viewer: a web app that shows a replay report and a playback
session as charts and tables. SvelteKit 3 with Svelte 5, run by Bun. Files it
opens are never uploaded. The [views](docs/views.md) and the
[styleguide](docs/styleguide.md) are described next to it, and
[diagnostics](../docs/diagnostics.md) describes what the server produces.
The image ships the third-party notices at `/third-party.txt`
(`static/third-party.txt` in this directory).

## What it opens

| Input                              | Made by                                                                                                            | Views                                              |
| ---------------------------------- | ------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------- |
| report link `/report/<id>#k=<key>` | `/replay report` or `/replay debug report` with the `BYTEBIN` publisher                                            | those of the report                                |
| `.replayreport` file, with its key | the same commands with the `FILE` publisher                                                                        | those of the report                                |
| `report.json`                      | `ReplayAnalyzer` and `ReplayReportCodec` in `replay-analysis`                                                      | Overview, Timeline, Segments, Packets              |
| session report                     | `/replay debug dump` (`plugins/ReplayStudio/diagnostics/<session>.json`)                                           | Playback                                           |
| inspection link `/inspect#k=<key>` | `/replay inspect`, while the server runs and the [relay](../docs/diagnostics.md#relay) is on                       | [Packet inspector](docs/views.md#packet-inspector) |
| editor link `/edit#k=<key>`        | `/replay edit`, while the server runs, the relay and the [editor](../docs/configuration.md#metadata-editor) are on | [Metadata editor](docs/views.md#metadata-editor)   |

Drop files on the page, or use **Choose files**. **Open example** loads a
reference recording from `src/lib/fixtures/`, with the player name and the
UUIDs replaced. Files opened this way live in the browser only; reloading the
page closes them.

## Addresses

| Address                             | Shows                                         |
| ----------------------------------- | --------------------------------------------- |
| `/`                                 | the start page: drop files here               |
| `/files`, `/files/<view>`           | the views of the files opened in this browser |
| `/report/<id>#k=<key>`              | the overview of a stored report               |
| `/report/<id>/<view>#k=<key>`       | its other views                               |
| `/inspect#k=<key>`, `/edit#k=<key>` | a live session                                |
| `/healthz`                          | `ok`, for health checks                       |

The key is in the fragment, which a browser never sends to a server, so it
reaches neither the viewer nor the store. A live session has no other address
than its key; the browser derives from it where the relay has the session. An address whose id has the wrong
shape is a 404 before any code runs (`src/params.ts`). Pages that read a key
run in the browser only (`ssr = false`).

## Architecture

```
browser ──────────────▶ viewer ──▶ bytebin
Minecraft servers ────▶   └─ /relay/
```

- **One server.** The built app and the relay run in one Bun process on one
  address, so the content security policy allows connections to the viewer's own
  origin only (`vite.config.ts`).
- **Reports** are stored encrypted in a [bytebin](https://github.com/lucko/bytebin)
  store. The viewer's server fetches them with the remote function
  `getReport` (`src/lib/reports/reports.remote.ts`) and passes the bytes on;
  the browser decrypts with the key of the link. The store needs no CORS
  settings and its address never reaches a browser.
- **The relay** (`relay/`) joins Minecraft servers with the browsers that open an
  inspection or editor session. What passes is encrypted with a key the relay
  never sees, and a server proves that it has the `RELAY_TOKEN` without sending
  it ([diagnostics](../docs/diagnostics.md#relay)). SvelteKit has no WebSockets,
  and its Bun adapter calls `Bun.serve` without a way to add them, so
  `server.ts` adds the relay to that call. It refuses to start when an adapter
  no longer works that way.

SvelteKit's remote functions and `await` in components are experimental; both
are switched on in `vite.config.ts`. The viewer uses them for fetching a
report and nowhere else.

## Run it

```
RELAY_TOKEN=<random secret> docker compose up -d
```

with the `docker-compose.yml` of a
[release](https://github.com/schmolldechse/replay-framework/releases) starts the
viewer on `127.0.0.1:8080` and a bytebin store on `127.0.0.1:8081`, where the
Minecraft server uploads to it. `openssl rand -base64 32` makes a token; the
Minecraft server reads the same one from its `secrets/relay-token`. Without a
token there are reports, but no inspector and no editor. Configure the Minecraft
server under [diagnostics](../docs/configuration.md#diagnostics-reports) and
[viewer and relay](../docs/configuration.md#viewer-and-relay).

Between releases the compose file names an image that is not published. Build it
under that name: `docker build -t ghcr.io/schmolldechse/replay-viewer:<version> .`

### https

Browsers decrypt only on https and `localhost`. For other machines, put a proxy
with a certificate in front of the viewer. It has to pass WebSockets on. Caddy
does so by itself and obtains the certificate too:

```
replay-viewer.example.org {
	reverse_proxy 127.0.0.1:8080
}
```

nginx has to be told, in the `server` that holds the certificate:

```nginx
location / {
	proxy_pass http://127.0.0.1:8080;
	proxy_http_version 1.1;
	proxy_set_header Host $http_host;
	proxy_set_header Upgrade $http_upgrade;
	proxy_set_header Connection "upgrade";
	proxy_read_timeout 1h;
}
```

Leave `HTTP_BIND` on `127.0.0.1` then, so that nobody goes past the proxy.

At the proxy of the store, block `/metrics` and `/admin`: bytebin serves its
metrics without authentication, and the reports need neither route. The
Minecraft server uploads with `POST /post`.

| Variable             | Meaning                                                                                                                                                           |
| -------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `BYTEBIN_URL`        | the store, as the viewer reaches it, `http` or `https` without credentials, query or fragment. Empty leaves reports off. An invalid value stops the start.        |
| `RELAY_TOKEN`        | the shared secret of the Minecraft servers, at least 16 characters, their [`relay.token`](../docs/configuration.md#viewer-and-relay). Empty leaves the relay off. |
| `RELAY_MAX_SESSIONS` | most sessions at once (100)                                                                                                                                       |
| `HOST`, `PORT`       | where to listen (`0.0.0.0` and `3000`)                                                                                                                            |

`BYTEBIN_URL` is declared in `src/env.ts`; `server.ts` reads those of the relay.
The compose file takes `HTTP_BIND` (`127.0.0.1:8080`) and `STORE_PORT` (`8081`).

## Develop

Requires [Bun](https://bun.sh) 1.5 or later; Node is not used.

```
bun install
bun run dev       # http://localhost:5173
bun run generate  # types and checks from the server's schemas
bun run check     # generated files up to date, svelte-kit sync, svelte-check
bun run format    # Prettier
bun test          # loading, decryption, analysis, the store and the relay
bun run build     # build/
bun run start     # server.ts: build/ on port 3000, with RELAY_TOKEN set also the relay
```

To work on the pages of a session without a Minecraft server, run
`bun run demo` beside `bun run dev`: it starts a relay on port 8787 with a
simulated inspector and editor and prints their links. The development server
passes the sessions on to it, or to `RELAY_URL`. The demo editor confirms a saved
change after eight seconds; `DEMO_CONFIRM` sets another time, and with `0` you
type `confirm`, `discard` or `conflict` in its terminal instead.

`#lib/<file>.ts` imports from `src/lib`; it is declared in `package.json`.
`bunfig.toml` installs only package versions that have been public for a week,
so a compromised release has time to be noticed and pulled.

## Layout

| Path                                       | Content                                                                                            |
| ------------------------------------------ | -------------------------------------------------------------------------------------------------- |
| `src/routes/`                              | the addresses above; `+layout.svelte` loads the styles                                             |
| `src/params.ts`                            | matchers of the route parameters                                                                   |
| `src/env.ts`, `src/hooks.server.ts`        | environment variables; headers of every response                                                   |
| `src/lib/generated/`                       | types and checks generated from the server's schemas; do not edit                                  |
| `src/lib/model.ts`                         | the document types the views use                                                                   |
| `src/lib/load.ts`, `src/lib/validate.ts`   | recognise and check a file; the first field missing or wrong is named                              |
| `src/lib/envelope.ts`, `src/lib/link.ts`   | decrypt reports; read the parts of a link                                                          |
| `src/lib/reports/`, `src/lib/server/`      | fetching a stored report; the store, server-only                                                   |
| `src/lib/workspace.svelte.ts`              | the files opened in this browser                                                                   |
| `src/lib/session/`                         | the browser's side of a session over the relay: link, encryption and client, whatever its protocol |
| `src/lib/inspect/`, `src/lib/edit/`        | the protocols of the inspector and the editor, and the logic of their views                        |
| `src/lib/components/brand/`                | the logo and the identity: logo, wordmark and area                                                 |
| `src/lib/components/edit/`                 | the parts of the metadata editor: form, value tree, confirmation and history                       |
| `src/lib/components/inspect/`              | the parts of the packet inspector: filter and packet detail                                        |
| `src/lib/components/report/`               | the frame of the views of a report                                                                 |
| `src/lib/components/shell/`                | the frame of the pages: header, views, content and errors                                          |
| `src/lib/components/start/`                | the parts of the start page: the key of an encrypted report                                        |
| `src/lib/components/ui/`                   | the reusable components, each with its stories in `src/stories/`                                   |
| `src/lib/views/`                           | the list of views and what each one shows                                                          |
| `src/lib/analysis.ts`, `src/lib/format.ts` | totals, stacked timeline, bursts and outliers; durations, sizes and counts                         |
| `src/app.css`                              | the tokens of the dark theme, Tailwind and the base styles                                         |
| `src/styles/`                              | adjustments to the chart library                                                                   |
| `server.ts`                                | the production server: the built app with the relay in it                                          |
| `relay/`                                   | the relay: sessions and forwarding, the proof of a server, and its place in a Bun server           |
| `testing/`                                 | the simulated server with a made-up inspector and editor, for the tests and `bun run demo`         |

Every kind of track has one color everywhere: global blue, world orange,
subject aqua, container yellow, terrain pink. A kind the viewer does not know is
gray and shown under its identifier. A status (healthy, warning, stall,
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
