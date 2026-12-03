// Looking through the packets of one track: filter, pages, searching on where
// pages come back empty, and the selected packet. It knows no view and no
// connection, only a source of packets.
import type { PacketDetail, PacketPage, PacketQuery, PacketRef, PacketSummary } from "../generated/inspector";

export interface PacketSource {
  packets(query: PacketQuery): Promise<PacketPage>;
  packet(ref: PacketRef): Promise<PacketDetail>;
}

export interface Filter {
  track: number;
  /** Packet types to list; none lists every type. */
  packetIds: number[];
  fromNanos?: number;
  /** Last position to list, to the millisecond. */
  toNanos?: number;
}

export type ListStatus =
  | "idle"
  | "loading"
  /** More packets follow. */
  | "more"
  /** Nothing was found for a while, or the search was stopped; it can go on. */
  | "paused"
  | "done"
  /** The list holds as many packets as it keeps. */
  | "full"
  | "failed";

export interface BrowseState {
  filter?: Filter;
  rows: PacketSummary[];
  status: ListStatus;
  /** Where the next page starts; its segment tells how far the search is. */
  next?: PacketRef;
  error?: string;
  selected?: PacketRef;
  detail?: PacketDetail;
  detailLoading: boolean;
  detailError?: string;
}

export interface BrowseLimits {
  /** Packets a load aims for. */
  page: number;
  /** Pages one load asks for before it pauses. */
  pagesPerLoad: number;
  /** Packets the list keeps. */
  rows: number;
}

const DEFAULTS: BrowseLimits = { page: 100, pagesPerLoad: 25, rows: 5000 };

export const sameRef = (a: PacketRef | undefined, b: PacketRef | undefined) =>
  a !== undefined && b !== undefined && a.track === b.track && a.segment === b.segment && a.frame === b.frame;

const message = (error: unknown) => (error instanceof Error ? error.message : String(error));

export class PacketBrowser {
  state: BrowseState = { rows: [], status: "idle", detailLoading: false };
  #source?: PacketSource;
  // Answers for an earlier filter or selection are dropped.
  #search = 0;
  #selection = 0;
  readonly #limits: BrowseLimits;

  constructor(
    private readonly changed: (state: BrowseState) => void = () => {},
    limits: Partial<BrowseLimits> = {},
  ) {
    this.#limits = { ...DEFAULTS, ...limits };
  }

  /** Takes a new source, for example after reconnecting; what was loaded stays. */
  use(source: PacketSource): void {
    this.stop();
    this.#source = source;
  }

  /** Lists the packets of a filter from its start. */
  apply(filter: Filter): Promise<void> {
    this.#search++;
    this.#update({ filter, rows: [], status: "idle", next: undefined, error: undefined });
    return this.#load();
  }

  /** Goes on where the list ends. */
  more(): Promise<void> {
    const { status, next } = this.state;
    const goesOn = status === "more" || status === "paused" || status === "failed";
    return goesOn && (next || status === "failed") ? this.#load() : Promise.resolve();
  }

  /** Stops a running search. */
  stop(): void {
    if (this.state.status !== "loading") return;
    this.#search++;
    this.#update({ status: "paused" });
  }

  async select(ref: PacketRef): Promise<void> {
    const selection = ++this.#selection;
    this.#update({ selected: ref, detail: undefined, detailError: undefined, detailLoading: true });
    try {
      const detail = await this.#require().packet(ref);
      if (selection === this.#selection) this.#update({ detail, detailLoading: false });
    } catch (error) {
      if (selection === this.#selection) this.#update({ detailError: message(error), detailLoading: false });
    }
  }

  async #load(): Promise<void> {
    const filter = this.state.filter;
    if (!filter) return;
    const search = ++this.#search;
    this.#update({ status: "loading", error: undefined });
    const before = this.state.rows.length;
    try {
      for (let pages = 0; pages < this.#limits.pagesPerLoad; pages++) {
        const room = this.#limits.rows - this.state.rows.length;
        const wanted = this.#limits.page - (this.state.rows.length - before);
        const page = await this.#require().packets({
          track: filter.track,
          limit: Math.min(wanted, room),
          ...(filter.packetIds.length ? { packetIds: filter.packetIds } : {}),
          ...(filter.fromNanos !== undefined ? { fromNanos: filter.fromNanos } : {}),
          // The server's end is exclusive.
          ...(filter.toNanos !== undefined ? { toNanos: filter.toNanos + 1e6 } : {}),
          ...(this.state.next ? { resumeAt: this.state.next } : {}),
        });
        if (search !== this.#search) return;
        this.#update({ rows: page.packets.length ? [...this.state.rows, ...page.packets] : this.state.rows, next: page.next });
        if (!page.next) return this.#update({ status: "done" });
        if (this.state.rows.length >= this.#limits.rows) return this.#update({ status: "full" });
        if (this.state.rows.length - before >= this.#limits.page) break;
      }
      this.#update({ status: this.state.rows.length > before ? "more" : "paused" });
    } catch (error) {
      if (search === this.#search) this.#update({ status: "failed", error: message(error) });
    }
  }

  #require(): PacketSource {
    if (!this.#source) throw new Error("There is no connection to the server.");
    return this.#source;
  }

  #update(change: Partial<BrowseState>): void {
    this.state = { ...this.state, ...change };
    this.changed(this.state);
  }
}
