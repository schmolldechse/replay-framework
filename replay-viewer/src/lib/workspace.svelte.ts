// The documents opened from files in this browser: a report and a session
// dump. They stay here; nothing is uploaded. Linked reports and live sessions
// do not pass through it.
import { goto } from "$app/navigation";
import { createContext } from "svelte";
import type { OpenFailure } from "./components/start/types.ts";
import { EnvelopeError, openEnvelope } from "./envelope";
import { LoadError, parse, readFile, type Loaded } from "./load";
import type { Documents } from "./views/navigation";

export const reason = (failure: unknown) =>
	failure instanceof LoadError || failure instanceof EnvelopeError ? failure.message : "The file could not be read.";

export class Workspace {
	documents = $state.raw<Documents>({});
	/** The last file that could not be opened. */
	failure = $state.raw<OpenFailure>();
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

	/** Reads dropped or chosen files, then shows what they added. */
	async read(files: File[]) {
		this.failure = undefined;
		const before = this.documents;
		for (const file of files) {
			try {
				const dropped = await readFile(file);
				if (dropped.kind === "sealed") this.sealed = { name: dropped.name, bytes: dropped.bytes };
				else this.accept(dropped);
			} catch (failure) {
				this.failure = { file: file.name, reason: reason(failure) };
			}
		}
		// A file that only failed or waits for its key leaves the page as it is.
		if (this.documents !== before) await this.show();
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
		this.failure = undefined;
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
		return report || session ? goto(report ? "/files" : "/files/playback") : Promise.resolve();
	}
}

/**
 * One workspace per application, handed down by the root layout: state in a
 * module would be shared by every request the server renders.
 */
export const [getWorkspace, setWorkspace] = createContext<Workspace>();
