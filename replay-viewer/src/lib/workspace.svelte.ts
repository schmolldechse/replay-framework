// The documents opened from files in this browser: a report and a session
// dump. They stay here; nothing is uploaded. Linked reports and live sessions
// do not pass through it.
import { goto } from "$app/navigation";
import { EnvelopeError, openEnvelope } from "./envelope";
import { LoadError, parse, readFile, type Loaded } from "./load";
import type { Documents } from "./views/navigation";

export const reason = (failure: unknown) =>
  failure instanceof LoadError || failure instanceof EnvelopeError ? failure.message : "could not be read.";

class Workspace {
  documents = $state.raw<Documents>({});
  error = $state<string>();
  /** An encrypted report that waits for its key. */
  sealed = $state.raw<{ name: string; bytes: Uint8Array<ArrayBuffer>; error?: string }>();

  get open() {
    return this.documents.report !== undefined || this.documents.session !== undefined;
  }

  private accept(loaded: Loaded) {
    this.documents =
      loaded.kind === "report"
        ? { ...this.documents, report: { name: loaded.name, report: loaded.report } }
        : { ...this.documents, session: { name: loaded.name, session: loaded.session } };
  }

  /** Reads dropped or chosen files, then shows the first document. */
  async read(files: File[]) {
    this.error = undefined;
    for (const file of files) {
      try {
        const dropped = await readFile(file);
        if (dropped.kind === "sealed") this.sealed = { name: dropped.name, bytes: dropped.bytes };
        else this.accept(dropped);
      } catch (failure) {
        this.error = `${file.name}: ${reason(failure)}`;
      }
    }
    await this.show();
  }

  async unseal(key: string) {
    const asked = this.sealed;
    if (!asked) return;
    try {
      this.accept(parse(asked.name, await openEnvelope(asked.bytes, key)));
      this.sealed = undefined;
      await this.show();
    } catch (failure) {
      this.sealed = { name: asked.name, bytes: asked.bytes, error: reason(failure) };
    }
  }

  async example() {
    this.error = undefined;
    const [report, session] = await Promise.all([import("./fixtures/report.json"), import("./fixtures/session.json")]);
    this.accept(parse("example report.json", JSON.stringify(report.default)));
    this.accept(parse("example session.json", JSON.stringify(session.default)));
    await this.show();
  }

  close(kind: "report" | "session") {
    const { [kind]: _closed, ...rest } = this.documents;
    this.documents = rest;
  }

  private show() {
    const { report, session } = this.documents;
    return report || session ? goto(report ? "/overview" : "/playback") : Promise.resolve();
  }
}

export const workspace = new Workspace();
