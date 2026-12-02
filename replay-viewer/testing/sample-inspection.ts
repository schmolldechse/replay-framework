// An invented replay that answers like a server: pages that read four
// segments at most, a rare packet type deep in the recording, long field
// trees and a packet that cannot be decoded.
import type {
  InspectionOverview,
  InspectorRequest,
  InspectorResponse,
  PacketDetail,
  PacketField,
  PacketPage,
  PacketQuery,
  PacketRef,
  PacketSummary,
} from "../src/lib/generated/inspector";

const SEGMENT_NANOS = 5e9;
const PACKETS_PER_SEGMENT = 30;
const SEGMENTS_PER_PAGE = 4;
/** The one segment that holds an explosion. */
export const RARE_SEGMENT = 150;

const TYPES = [
  { id: 1, name: "add_entity" },
  { id: 2, name: "set_entity_motion" },
  { id: 3, name: "set_entity_data" },
  { id: 4, name: "level_chunk_with_light" },
  { id: 5, name: "explode" },
  { id: 6, name: "system_chat" },
].map((type) => ({ ...type, name: `minecraft:${type.name}` }));

export const overview: InspectionOverview = {
  replayId: "5b1e7c9a-0000-4000-8000-000000000042",
  durationNanos: 200 * SEGMENT_NANOS,
  tracks: [
    { id: 0, kind: "GLOBAL", label: "", segments: 0 },
    { id: 1, kind: "WORLD", world: "minecraft:overworld", label: "", segments: 200 },
    { id: 2, kind: "STATE", world: "minecraft:overworld", label: "Steve", segments: 3 },
  ],
  packetTypes: TYPES,
};

function summary(ref: PacketRef): PacketSummary {
  const rare = ref.segment === RARE_SEGMENT && ref.frame === 7;
  const type = rare ? TYPES[4]! : TYPES[[0, 1, 1, 2, 1, 3, 5][(ref.segment + ref.frame) % 7]!]!;
  const elapsed = ref.segment * SEGMENT_NANOS + ref.frame * (SEGMENT_NANOS / PACKETS_PER_SEGMENT) + 1_234_567;
  return {
    ref,
    elapsedNanos: Math.round(elapsed),
    serverTick: Math.floor(elapsed / 5e7),
    sequence: ref.frame,
    packetId: type.id,
    name: type.name,
    disposition: type.id === 2 ? "STATEFUL" : "TRANSIENT",
    payloadBytes: type.id === 4 ? 91_204 : 12 + ((ref.segment * 7 + ref.frame) % 40),
  };
}

export function page(query: PacketQuery): PacketPage {
  const segments = overview.tracks.find((track) => track.id === query.track)?.segments ?? 0;
  const from = query.fromNanos ?? 0;
  const to = query.toNanos ?? Infinity;
  const limit = query.limit ?? 100;
  const packets: PacketSummary[] = [];
  const first = query.resumeAt?.segment ?? Math.floor(from / SEGMENT_NANOS);
  let frame = query.resumeAt?.frame ?? 0;
  for (let segment = first, read = 0; segment < segments && segment * SEGMENT_NANOS < to; segment++, read++) {
    if (read === SEGMENTS_PER_PAGE) return { packets, next: { track: query.track, segment, frame: 0 } };
    for (; frame < PACKETS_PER_SEGMENT; frame++) {
      const candidate = summary({ track: query.track, segment, frame });
      if (candidate.elapsedNanos < from || candidate.elapsedNanos >= to) continue;
      if (query.packetIds?.length && !query.packetIds.includes(candidate.packetId)) continue;
      if (packets.length === limit) return { packets, next: candidate.ref };
      packets.push(candidate);
    }
    frame = 0;
  }
  return { packets };
}

const leaf = (name: string, type: string, value: string): PacketField => ({ name, type, value, children: [], truncated: false });
const node = (name: string, type: string, children: PacketField[], truncated = false): PacketField =>
  ({ name, type, children, truncated });

export function detail(ref: PacketRef): PacketDetail {
  const info = summary(ref);
  const length = Math.min(info.payloadBytes, 64 * 1024);
  const payload = Uint8Array.from({ length }, (_, index) => (index * 31 + ref.segment + ref.frame) % 256);
  const common = {
    summary: info,
    world: "minecraft:overworld",
    payload: Buffer.from(payload).toString("base64"),
    payloadTruncated: info.payloadBytes > length,
  };
  if (info.name === "minecraft:system_chat") {
    return { ...common, undecoded: "the packet cannot be decoded: Missing registry: minecraft:chat_type" };
  }
  return {
    ...common,
    fields: node("packet", "ClientboundSetEntityDataPacket", [
      leaf("id", "int", String(1000 + ref.frame)),
      node("position", "Vec3", [leaf("x", "double", "128.5"), leaf("y", "double", "64.0"), leaf("z", "double", "-12.25")]),
      node("packedItems", "List", [
        node("0", "DataValue", [leaf("id", "int", "8"), leaf("serializer", "EntityDataSerializer", "#3"), leaf("value", "float", "20.0")]),
        node("1", "DataValue", [leaf("id", "int", "2"), leaf("value", "Component", "A very long custom name that has to wrap somewhere in a narrow panel")]),
      ], true),
    ]),
  };
}

export function answer(request: InspectorRequest): InspectorResponse {
  switch (request.type) {
    case "overview":
      return { type: "overview", request: request.request, overview };
    case "packets":
      return { type: "packets", request: request.request, page: page(request.query) };
    case "packet":
      return { type: "packet", request: request.request, packet: detail(request.ref) };
  }
}
