// The life of an editor page: connecting, saving, waiting for the
// confirmation on the server, the history, the end of the session and
// reconnecting. What the form holds is the matter of form.ts.
import type { Draft, EditorOverview, HistoryPage, HistoryRevision, Proposal, Resolution } from "../generated/editor";
import { describeEnd, type SessionEnd, SessionError } from "../session/client";
import { EDITOR } from "./client";
import { draft, type Form, newForm, rebase, take, tooLarge } from "./form";

/** What the page needs of a connection; EditorClient is one. */
export interface Editing {
  readonly ended: Promise<SessionEnd>;
  overview(): Promise<EditorOverview>;
  history(before?: number): Promise<HistoryPage>;
  propose(draft: Draft): Promise<Proposal>;
  outcome(code: string): Promise<Resolution>;
  close(): void;
}

export interface Notice {
  tone: "done" | "info" | "problem";
  text: string;
}

export interface History {
  revisions: HistoryRevision[];
  next?: number;
  loading: boolean;
  error?: string;
}

export interface EditorState {
  phase: "connecting" | "open" | "ended";
  end?: SessionEnd;
  /** Why it ended, in words. */
  message?: string;
  form?: Form;
  saving: boolean;
  /** The change that waits for its confirmation on the server. */
  pending?: Proposal;
  notice?: Notice;
  history: History;
}

const KEPT = "Your edits are kept.";

export class EditorController {
  state: EditorState = { phase: "connecting", saving: false, history: { revisions: [], loading: false } };
  #client?: Editing;
  #attempt = 0;
  /** The form as it was when the pending proposal was made of it. */
  #sent?: Form;
  #historyLoad = 0;

  constructor(
    private readonly open: () => Promise<Editing>,
    private readonly changed: (state: EditorState) => void = () => {},
  ) {}

  async connect(): Promise<void> {
    const attempt = ++this.#attempt;
    this.#client?.close();
    this.#client = undefined;
    this.#update({ phase: "connecting", end: undefined, message: undefined, saving: false });
    try {
      const client = await this.open();
      if (attempt !== this.#attempt) return client.close();
      this.#client = client;
      const overview = await client.overview();
      if (attempt !== this.#attempt) return;
      const form = this.state.form ? rebase(this.state.form, overview) : newForm(overview);
      this.#update({ phase: "open", form });
      void client.ended.then((end) => attempt === this.#attempt && this.#over(end));
      void this.loadHistory(true);
      if (this.state.pending) void this.#watch(client, this.state.pending.code);
    } catch (error) {
      if (attempt !== this.#attempt) return;
      const end = error instanceof SessionError ? (error.end ?? "PROTOCOL") : "PROTOCOL";
      this.#over(end, error instanceof Error ? error.message : undefined);
    }
  }

  edit(change: (form: Form) => Form): void {
    if (this.state.phase === "open" && this.state.form) this.#update({ form: change(this.state.form) });
  }

  take(revision: HistoryRevision): void {
    if (this.state.phase !== "open" || !this.state.form) return;
    this.#update({
      form: take(this.state.form, revision),
      notice: { tone: "info", text: `Revision ${revision.revision} is in the form. Nothing is saved yet.` },
    });
  }

  async save(): Promise<void> {
    const client = this.#client;
    const form = this.state.form;
    if (!client || !form || this.state.phase !== "open" || this.state.saving) return;
    const made = draft(form);
    if (!made) return;
    if (tooLarge(made)) {
      this.#update({ notice: { tone: "problem", text: "This change is too large to send. Make it in smaller steps." } });
      return;
    }
    this.#update({ saving: true, notice: undefined });
    try {
      const pending = await client.propose(made);
      if (client !== this.#client) return;
      this.#sent = form;
      this.#update({ saving: false, pending });
      void this.#watch(client, pending.code);
    } catch (error) {
      if (client !== this.#client) return;
      this.#update({ saving: false });
      if (error instanceof SessionError && error.end) return;
      // The server may have refused because its state moved on.
      const moved = await this.#reload(client);
      this.#update({
        notice: {
          tone: "problem",
          text: moved
            ? `The metadata changed meanwhile. ${KEPT} Check the marked fields and save again.`
            : `The server refused the change: ${error instanceof Error ? error.message : "unknown reason"}`,
        },
      });
    }
  }

  async loadHistory(restart = false): Promise<void> {
    const client = this.#client;
    const history = this.state.history;
    if (!client || this.state.phase !== "open" || (!restart && (history.loading || history.next === undefined))) return;
    const load = ++this.#historyLoad;
    this.#update({ history: { ...history, loading: true, error: undefined } });
    try {
      const page = await client.history(restart ? undefined : history.next);
      if (load !== this.#historyLoad) return;
      const revisions = restart ? page.revisions : [...history.revisions, ...page.revisions];
      this.#update({ history: { revisions, next: page.next, loading: false } });
    } catch (error) {
      if (load !== this.#historyLoad) return;
      this.#update({ history: { ...history, loading: false, error: error instanceof Error ? error.message : "could not be read" } });
    }
  }

  close(): void {
    this.#attempt++;
    this.#historyLoad++;
    this.#client?.close();
    this.#client = undefined;
  }

  async #watch(client: Editing, code: string): Promise<void> {
    let resolution: Resolution;
    try {
      resolution = await client.outcome(code);
    } catch (error) {
      if (client !== this.#client || this.state.pending?.code !== code || (error instanceof SessionError && error.end)) return;
      this.#update({ pending: undefined, notice: { tone: "problem", text: `The server no longer knows this change. ${KEPT}` } });
      return;
    }
    // A newer save of this page replaces the code; its answer may come first.
    if (client !== this.#client || this.state.pending?.code !== code) return;
    if (resolution.outcome === "REPLACED" && this.state.saving) return;
    const sent = this.#sent;
    this.#sent = undefined;
    this.#update({ pending: undefined });
    switch (resolution.outcome) {
      case "APPLIED":
        await this.#reload(client, sent);
        this.#update({ notice: { tone: "done", text: `Written as revision ${resolution.revision}.` } });
        void this.loadHistory(true);
        break;
      case "CONFLICT":
        await this.#reload(client);
        this.#update({ notice: { tone: "problem", text: `The metadata changed meanwhile, so nothing was written. ${KEPT}` } });
        void this.loadHistory(true);
        break;
      case "DISCARDED":
        this.#update({ notice: { tone: "info", text: `The change was discarded on the server. ${KEPT}` } });
        break;
      case "REPLACED":
        this.#update({ notice: { tone: "info", text: `Another save replaced this change. ${KEPT}` } });
        break;
      case "FAILED":
        this.#update({ notice: { tone: "problem", text: `The server could not write the change; see its log. ${KEPT}` } });
        break;
    }
  }

  /** Reads the state again and lays the form over it. Tells whether the revision moved. */
  async #reload(client: Editing, written?: Form): Promise<boolean> {
    try {
      const overview = await client.overview();
      const form = this.state.form;
      if (client !== this.#client || !form) return false;
      const moved = overview.revision !== form.base.revision;
      this.#update({ form: rebase(form, overview, written) });
      return moved;
    } catch {
      return false;
    }
  }

  #over(end: SessionEnd, message?: string): void {
    this.#historyLoad++;
    this.#update({
      phase: "ended",
      end,
      message: message ?? describeEnd(end, EDITOR.noun),
      saving: false,
      // After a lost connection the session may live on, and with it the code.
      pending: end === "CONNECTION_LOST" ? this.state.pending : undefined,
      history: { ...this.state.history, loading: false },
    });
  }

  #update(change: Partial<EditorState>): void {
    this.state = { ...this.state, ...change };
    this.changed(this.state);
  }
}
