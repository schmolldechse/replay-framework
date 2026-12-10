<script lang="ts">
  import { page } from "$app/state";
  import "../app.css";
  import KeyPrompt from "#lib/components/KeyPrompt.svelte";
  import Logo from "#lib/components/Logo.svelte";
  import { workspace } from "#lib/workspace.svelte.ts";

  let { children } = $props();

  // Theme: system by default; the choice is a per-browser convenience.
  const THEMES = ["system", "light", "dark"] as const;
  let theme = $state<(typeof THEMES)[number]>("system");

  $effect(() => {
    const stored = localStorage.getItem("replay-viewer-theme");
    theme = stored === "light" || stored === "dark" ? stored : "system";
  });

  function cycle() {
    theme = THEMES[(THEMES.indexOf(theme) + 1) % THEMES.length]!;
    if (theme === "system") delete document.documentElement.dataset.theme;
    else document.documentElement.dataset.theme = theme;
    try {
      if (theme === "system") localStorage.removeItem("replay-viewer-theme");
      else localStorage.setItem("replay-viewer-theme", theme);
    } catch {
      /* storage unavailable */
    }
  }

  // Live sessions take no files.
  const takesFiles = $derived(!/^\/[ie]\//.test(page.url.pathname));
  const wide = $derived(page.url.pathname.startsWith("/i/"));
  let dragging = $state(false);

  function onDrop(event: DragEvent) {
    event.preventDefault();
    dragging = false;
    const files = [...(event.dataTransfer?.files ?? [])];
    if (takesFiles && files.length) void workspace.read(files);
  }
</script>

<svelte:window
  ondragover={(event) => { event.preventDefault(); dragging = takesFiles; }}
  ondragleave={(event) => { if (!event.relatedTarget) dragging = false; }}
  ondrop={onDrop} />

<header class="top">
  <a class="brand" href="/" aria-label="Replay diagnostics, start"><Logo size={26} label="" /><span>Replay diagnostics</span></a>
  <button class="button end" type="button" aria-label="Switch theme" onclick={cycle}>Theme: {theme}</button>
</header>

<main class:wide>
  {@render children()}
</main>

{#if workspace.sealed}
  <KeyPrompt name={workspace.sealed.name} error={workspace.sealed.error}
             onsubmit={(key) => workspace.unseal(key)} oncancel={() => (workspace.sealed = undefined)} />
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
  .end { margin-left: auto; }
  main { max-width: 1280px; margin: 0 auto; padding: 24px 24px 64px; }
  main.wide { max-width: 1680px; }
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
    main { padding: 16px 16px 48px; }
  }
</style>
