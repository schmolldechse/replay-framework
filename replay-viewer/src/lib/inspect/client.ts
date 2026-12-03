// The questions of the inspector, asked in a session.
import type {
  InspectionOverview,
  InspectorRequest,
  InspectorResponse,
  PacketDetail,
  PacketPage,
  PacketQuery,
  PacketRef,
} from "../generated/inspector";
import { inspectorResponse } from "../generated/validators";
import { type ConnectOptions, type Protocol, SessionClient, type SessionEnd } from "../session/client";
import type { SessionLink } from "../session/link";

export const INSPECTOR: Protocol = { purpose: "inspect", noun: "inspection", responses: inspectorResponse };

type Answer<T extends InspectorResponse["type"]> = Extract<InspectorResponse, { type: T; request: number }>;
type Question = InspectorRequest extends infer R ? (R extends InspectorRequest ? Omit<R, "request"> : never) : never;
/** Checks a question against the schema's types; the session numbers it. */
const question = (asked: Question) => asked;

export class InspectorClient {
  private constructor(private readonly session: SessionClient) {}

  static async connect(link: SessionLink, options: ConnectOptions): Promise<InspectorClient> {
    return new InspectorClient(await SessionClient.connect(link, INSPECTOR, options));
  }

  /** Settles once, when the connection has ended for whatever reason. */
  get ended(): Promise<SessionEnd> {
    return this.session.ended;
  }

  async overview(): Promise<InspectionOverview> {
    return (await this.session.ask<Answer<"overview">>(question({ type: "overview" }), "overview")).overview;
  }

  async packets(query: PacketQuery): Promise<PacketPage> {
    return (await this.session.ask<Answer<"packets">>(question({ type: "packets", query }), "packets")).page;
  }

  async packet(ref: PacketRef): Promise<PacketDetail> {
    return (await this.session.ask<Answer<"packet">>(question({ type: "packet", ref }), "packet")).packet;
  }

  close(): void {
    this.session.close();
  }
}
