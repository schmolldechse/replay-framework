// The life of an inspection page: connecting, the overview, the end of the
// session and reconnecting. The packets themselves are the browser's matter.
import type { InspectionOverview } from "../generated/inspector";
import { type BrowseLimits, type BrowseState, PacketBrowser, type PacketSource } from "./browse";
import { describeEnd, type SessionEnd, SessionError } from "../session/client";
import { INSPECTOR } from "./client";

/** What the page needs of a connection; InspectorClient is one. */
export interface Inspector extends PacketSource {
  readonly ended: Promise<SessionEnd>;
  overview(): Promise<InspectionOverview>;
  close(): void;
}

export interface InspectionState {
  phase: "connecting" | "open" | "ended";
  overview?: InspectionOverview;
  end?: SessionEnd;
  /** Why it ended, in words. */
  message?: string;
}

export class InspectionController {
  state: InspectionState = { phase: "connecting" };
  readonly browser: PacketBrowser;
  #client?: Inspector;
  #attempt = 0;

  constructor(
    private readonly open: () => Promise<Inspector>,
    private readonly changed: (state: InspectionState) => void = () => {},
    browsed: (state: BrowseState) => void = () => {},
    limits: Partial<BrowseLimits> = {},
  ) {
    this.browser = new PacketBrowser(browsed, limits);
  }

  /** The session may still be there after a lost connection; it waits a minute for its browsers. */
  get canReconnect(): boolean {
    return this.state.phase === "ended" && this.state.end === "CONNECTION_LOST";
  }

  async connect(): Promise<void> {
    const attempt = ++this.#attempt;
    this.#client?.close();
    this.#client = undefined;
    this.#update({ phase: "connecting", end: undefined, message: undefined });
    try {
      const client = await this.open();
      if (attempt !== this.#attempt) return client.close();
      this.#client = client;
      const overview = await client.overview();
      if (attempt !== this.#attempt) return;
      this.browser.use(client);
      this.#update({ phase: "open", overview });
      void client.ended.then((end) => {
        if (attempt !== this.#attempt) return;
        this.browser.stop();
        this.#update({ phase: "ended", end, message: describeEnd(end, INSPECTOR.noun) });
      });
      const first = overview.tracks.find((track) => track.segments > 0);
      if (!this.browser.state.filter && first) await this.browser.apply({ track: first.id, packetIds: [] });
    } catch (error) {
      if (attempt !== this.#attempt) return;
      const end = error instanceof SessionError ? (error.end ?? "PROTOCOL") : "PROTOCOL";
      this.#update({ phase: "ended", end, message: error instanceof Error ? error.message : describeEnd(end, INSPECTOR.noun) });
    }
  }

  close(): void {
    this.#attempt++;
    this.browser.stop();
    this.#client?.close();
    this.#client = undefined;
  }

  #update(change: Partial<InspectionState>): void {
    this.state = { ...this.state, ...change };
    this.changed(this.state);
  }
}
