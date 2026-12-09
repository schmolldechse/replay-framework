<script lang="ts">
  import DropZone from "./components/DropZone.svelte";
  import KeyPrompt from "./components/KeyPrompt.svelte";
  import Logo from "./components/Logo.svelte";
  import { EnvelopeError, openEnvelope } from "./lib/envelope";
  import { fetchReport, parseLink } from "./lib/link";
  import { LoadError, parse, readFile, type Loaded } from "./lib/load";
  import type { ReplayReport, SessionDump } from "./lib/model";
  import { parseSessionLink, type SessionLink } from "./lib/session/link";
  import Editor from "./views/Editor.svelte";
  import Inspector from "./views/Inspector.svelte";
  import Overview from "./views/Overview.svelte";
  import Packets from "./views/Packets.svelte";
  import Segments from "./views/Segments.svelte";
  import Session from "./views/Session.svelte";
  import Timeline from "./views/Timeline.svelte";

  type View = "overview" | "timeline" | "segments" | "packets" | "session";
  const REPORT_VIEWS: { id: View; label: string }[] = [
    { id: "overview", label: "Overview" },
    { id: "timeline", label: "Timeline" },
    { id: "segments", label: "Segments" },
    { id: "packets", label: "Packets" },
  ];

  let report = $state<{ name: string; report: ReplayReport }>();
  let session = $state<{ name: string; session: SessionDump }>();
  let error = $state<string>();
  let dragging = $state(false);
  let view = $state<View>(viewFromHash());

  const views = $derived([
    ...(report ? REPORT_VIEWS : []),
    ...(session ? [{ id: "session" as View, label: "Playback" }] : []),
  ]);
  const current = $derived(views.some((entry) => entry.id === view) ? view : views[0]?.id);

  // A session link opens a page of its own; the link stays in the address, so
  // that reloading connects again while the session lasts.
  const SESSIONS = { i: "inspection", e: "editor" } as const;
  interface SessionPage {
    route: keyof typeof SESSIONS;
    link: SessionLink;
  }

  function sessionFromHash(): SessionPage | undefined {
    for (const route of Object.keys(SESSIONS) as SessionPage["route"][]) {
      const link = parseSessionLink(route, location.hash);
      if (link) return { route, link };
    }
    return undefined;
  }

  const addressOf = ({ route, link }: SessionPage) => `#/${route}/${link.session}?k=${link.key}`;

  let page = $state.raw(sessionFromHash());
  /** Set by a page that holds edits which leaving would lose. */
  let unsaved = $state(false);
  const mayLeave = () => !unsaved || confirm("Close the editor? Edits that are not written yet are lost.");

  function followHash() {
    const next = sessionFromHash();
    if (page && (!next || addressOf(next) !== addressOf(page)) && !mayLeave()) {
      history.replaceState(null, "", addressOf(page));
      return;
    }
    if (!next || !page || addressOf(next) !== addressOf(page)) {
      page = next;
      unsaved = false;
    }
    if (next) return;
    if (parseLink(location.hash)) void followLink();
    else view = viewFromHash();
  }

  function closeSession() {
    if (!mayLeave()) return;
    history.replaceState(null, "", "#/");
    page = undefined;
    unsaved = false;
  }

  function viewFromHash(): View {
    const id = location.hash.replace(/^#\/?/, "");
    return (["overview", "timeline", "segments", "packets", "session"] as View[]).includes(id as View) ? (id as View) : "overview";
  }

  // While a report is open by its link, the address keeps that link, so that
  // reloading the page opens the report again.
  let linked = $state(false);

  function show(id: View) {
    view = id;
    if (!linked) history.replaceState(null, "", `#/${id}`);
  }

  function accept(loaded: Loaded) {
    if (loaded.kind === "report") {
      report = { name: loaded.name, report: loaded.report };
      if (!session) show("overview");
    } else {
      session = { name: loaded.name, session: loaded.session };
      if (!report) show("session");
    }
  }

  const reason = (failure: unknown) =>
    failure instanceof LoadError || failure instanceof EnvelopeError ? failure.message : "could not be read.";

  let sealed = $state<{ name: string; bytes: Uint8Array<ArrayBuffer>; error?: string }>();

  async function open(files: File[]) {
    error = undefined;
    for (const file of files) {
      try {
        const dropped = await readFile(file);
        if (dropped.kind === "sealed") sealed = { name: dropped.name, bytes: dropped.bytes };
        else accept(dropped);
      } catch (failure) {
        error = `${file.name}: ${reason(failure)}`;
      }
    }
  }

  async function unseal(key: string) {
    const asked = sealed;
    if (!asked) return;
    try {
      accept(parse(asked.name, await openEnvelope(asked.bytes, key)));
      sealed = undefined;
    } catch (failure) {
      sealed = { name: asked.name, bytes: asked.bytes, error: reason(failure) };
    }
  }

  let fetching = $state(false);

  async function followLink() {
    const link = parseLink(location.hash);
    if (!link) return;
    error = undefined;
    fetching = true;
    try {
      const loaded = parse(`report ${link.id}`, await fetchReport(link));
      linked = true;
      report = undefined;
      session = undefined;
      accept(loaded);
    } catch (failure) {
      error = `Report link: ${reason(failure)}`;
    } finally {
      fetching = false;
    }
  }
  void followLink();

  async function openExample() {
    error = undefined;
    const [reportJson, sessionJson] = await Promise.all([import("./fixtures/report.json"), import("./fixtures/session.json")]);
    accept(parse("example report.json", JSON.stringify(reportJson.default)));
    accept(parse("example session.json", JSON.stringify(sessionJson.default)));
    show("overview");
  }

  function close(kind: "report" | "session") {
    if (kind === "report") report = undefined;
    else session = undefined;
    if (linked) {
      linked = false;
      history.replaceState(null, "", "#/");
    }
  }

  // Theme: system by default; the choice is a per-browser convenience.
  const THEMES = ["system", "light", "dark"] as const;
  let theme = $state<(typeof THEMES)[number]>(readTheme());
  function readTheme() {
    try {
      const stored = localStorage.getItem("replay-viewer-theme");
      return stored === "light" || stored === "dark" ? stored : "system";
    } catch {
      return "system";
    }
  }
  $effect(() => {
    if (theme === "system") delete document.documentElement.dataset.theme;
    else document.documentElement.dataset.theme = theme;
    try { localStorage.setItem("replay-viewer-theme", theme); } catch { /* storage unavailable */ }
  });

  function onDrop(event: DragEvent) {
    event.preventDefault();
    dragging = false;
    if (page) return;
    const files = [...(event.dataTransfer?.files ?? [])];
    if (files.length) void open(files);
  }
</script>

<svelte:window
  onhashchange={followHash}
  ondragover={(event) => { event.preventDefault(); dragging = !page; }}
  ondragleave={(event) => { if (!event.relatedTarget) dragging = false; }}
  ondrop={onDrop} />

<header class="top">
  <a class="brand" href="#/overview" aria-label="Replay diagnostics, start"><Logo size={26} label="" /><span>Replay diagnostics</span></a>
  {#if views.length && !page}
    <nav aria-label="Views">
      {#each views as entry (entry.id)}
        <a href={`#/${entry.id}`} aria-current={current === entry.id ? "page" : undefined}
           onclick={(event) => { event.preventDefault(); show(entry.id); }}>{entry.label}</a>
      {/each}
    </nav>
  {/if}
  <div class="end">
    {#if page}
      <span class="file">{SESSIONS[page.route]} <span class="mono">{page.link.session.slice(0, 8)}</span>
        <button type="button" aria-label={`Close ${SESSIONS[page.route]}`} onclick={closeSession}>×</button></span>
    {/if}
    {#if report && !page}
      <span class="file" title={report.name}><span class="mono">{report.report.replay.replayId.slice(0, 8)}</span>
        <button type="button" aria-label="Close report" onclick={() => close("report")}>×</button></span>
    {/if}
    {#if session && !page}
      <span class="file" title={session.name}>session <span class="mono">{session.session.session.slice(0, 8)}</span>
        <button type="button" aria-label="Close session dump" onclick={() => close("session")}>×</button></span>
    {/if}
    <button class="button" type="button" aria-label="Switch theme"
            onclick={() => (theme = THEMES[(THEMES.indexOf(theme) + 1) % THEMES.length]!)}>Theme: {theme}</button>
  </div>
</header>

<main class:wide={page?.route === "i"}>
  {#if page}
    {#key addressOf(page)}
      {#if page.route === "i"}
        <Inspector link={page.link} />
      {:else}
        <Editor link={page.link} bind:unsaved />
      {/if}
    {/key}
  {:else}
  {#if error && views.length}
    <p class="error" role="alert">{error}</p>
  {/if}
  {#if fetching}
    <p class="muted" role="status">Fetching and decrypting the report ...</p>
  {:else if !views.length}
    <DropZone onfiles={open} onexample={openExample} {error} />
  {:else}
    <!-- A view that fails on a document leaves the rest of the page usable. -->
    {#key `${current} ${report?.name} ${session?.name}`}
      <svelte:boundary>
        {@render content()}
        {#snippet failed()}
          <p class="error" role="alert">This view could not show the file. Try another view or file.</p>
        {/snippet}
      </svelte:boundary>
    {/key}
  {/if}
  {/if}
</main>

{#snippet content()}
  {#if current === "overview" && report}
    <Overview report={report.report} />
  {:else if current === "timeline" && report}
    <Timeline report={report.report} />
  {:else if current === "segments" && report}
    <Segments report={report.report} />
  {:else if current === "packets" && report}
    <Packets report={report.report} />
  {:else if current === "session" && session}
    <Session session={session.session} replayMatches={report ? report.report.replay.replayId === session.session.replay : undefined} />
  {/if}
{/snippet}

{#if sealed}
  <KeyPrompt name={sealed.name} error={sealed.error} onsubmit={unseal} oncancel={() => (sealed = undefined)} />
{/if}

{#if dragging}
  <div class="drop" aria-hidden="true"><div>Drop to open</div></div>
{/if}

<style>
  .top {
    position: sticky; top: 0; z-index: 2;
    display: flex; flex-wrap: wrap; align-items: center; gap: 8px 24px;
    padding: 10px 24px; background: var(--surface-raised); border-bottom: 1px solid var(--line);
  }
  .brand { display: flex; align-items: center; gap: 10px; color: var(--ink); text-decoration: none; font-weight: 600; font-family: var(--font-brand); }
  nav { display: flex; flex-wrap: wrap; gap: 4px; }
  nav a {
    padding: 6px 12px; border-radius: var(--radius); color: var(--ink-secondary); text-decoration: none; font-weight: 500;
  }
  nav a:hover { background: var(--surface-hover); color: var(--ink); }
  nav a[aria-current="page"] { background: var(--accent-subtle); color: var(--ink); }
  .end { margin-left: auto; display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
  .file {
    display: inline-flex; align-items: center; gap: 6px; padding: 3px 4px 3px 10px; font-size: 13px;
    border: 1px solid var(--line); border-radius: 999px; color: var(--ink-secondary);
  }
  .file button {
    border: 0; background: transparent; color: var(--ink-muted); cursor: pointer; font-size: 16px; line-height: 1;
    width: 24px; height: 24px; border-radius: 50%;
  }
  .file button:hover { background: var(--surface-hover); color: var(--ink); }
  main { max-width: 1280px; margin: 0 auto; padding: 24px 24px 64px; }
  main.wide { max-width: 1680px; }
  .error { color: var(--failure-text); font-weight: 500; }
  .drop {
    position: fixed; inset: 0; z-index: 3; display: grid; place-items: center;
    background: color-mix(in srgb, var(--surface-page) 80%, transparent);
  }
  .drop div {
    padding: 32px 48px; border: 2px dashed var(--accent); border-radius: var(--radius-lg);
    background: var(--surface-raised); font-size: 18px; font-weight: 600;
  }
  @media (max-width: 640px) {
    .top { padding: 10px 16px; }
    .end { margin-left: 0; }
    main { padding: 16px 16px 48px; }
  }
</style>
