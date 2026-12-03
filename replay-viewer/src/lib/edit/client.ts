// The questions of the metadata editor, asked in a session. Nothing asked
// here writes anything: the server writes once a proposal is confirmed there.
import type {
  Draft,
  EditorOverview,
  EditorRequest,
  EditorResponse,
  HistoryPage,
  Proposal,
  Resolution,
} from "../generated/editor";
import { editorResponse } from "../generated/validators";
import { type ConnectOptions, type Protocol, SessionClient, type SessionEnd } from "../session/client";
import type { SessionLink } from "../session/link";

export const EDITOR: Protocol = { purpose: "edit", noun: "editor", responses: editorResponse };

type Answer<T extends EditorResponse["type"]> = Extract<EditorResponse, { type: T; request: number }>;
type Question = EditorRequest extends infer R ? (R extends EditorRequest ? Omit<R, "request"> : never) : never;
/** Checks a question against the schema's types; the session numbers it. */
const question = (asked: Question) => asked;

export class EditorClient {
  private constructor(private readonly session: SessionClient) {}

  static async connect(link: SessionLink, options: ConnectOptions): Promise<EditorClient> {
    return new EditorClient(await SessionClient.connect(link, EDITOR, options));
  }

  /** Settles once, when the connection has ended for whatever reason. */
  get ended(): Promise<SessionEnd> {
    return this.session.ended;
  }

  async overview(): Promise<EditorOverview> {
    return (await this.session.ask<Answer<"overview">>(question({ type: "overview" }), "overview")).overview;
  }

  async history(before?: number): Promise<HistoryPage> {
    const asked = question(before === undefined ? { type: "history" } : { type: "history", before });
    return (await this.session.ask<Answer<"history">>(asked, "history")).history;
  }

  async propose(draft: Draft): Promise<Proposal> {
    return (await this.session.ask<Answer<"proposal">>(question({ type: "propose", draft }), "proposal")).proposal;
  }

  /** What became of a proposal; answered once that is known. */
  async outcome(code: string): Promise<Resolution> {
    return (await this.session.ask<Answer<"resolved">>(question({ type: "await", code }), "resolved")).resolution;
  }

  close(): void {
    this.session.close();
  }
}
