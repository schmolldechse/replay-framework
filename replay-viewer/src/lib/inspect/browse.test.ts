import { describe, expect, test } from "bun:test";
import { detail, overview, page, RARE_SEGMENT } from "../../../testing/sample-inspection";
import { PacketBrowser, type PacketSource } from "./browse";
import { type InspectorEnd, InspectorError } from "./client";
import { type Inspector, InspectionController } from "./controller";
import { hexDump, search } from "./fields";
import { parsePosition, precise } from "./time";

const source: PacketSource = {
  packets: async (query) => page(query),
  packet: async (ref) => detail(ref),
};

function browser(limits = {}, from: PacketSource = source) {
  const made = new PacketBrowser(undefined, limits);
  made.use(from);
  return made;
}

describe("packet browser", () => {
  test("loads a page of packets and goes on", async () => {
    const list = browser();
    await list.apply({ track: 1, packetIds: [] });
    expect(list.state.rows).toHaveLength(100);
    expect(list.state.status).toBe("more");
    await list.more();
    expect(list.state.rows).toHaveLength(200);
    expect(new Set(list.state.rows.map((row) => `${row.ref.segment}/${row.ref.frame}`)).size).toBe(200);
  });

  test("reaches the end", async () => {
    const list = browser();
    await list.apply({ track: 2, packetIds: [] });
    expect([list.state.rows.length, list.state.status]).toEqual([90, "done"]);
  });

  test("searches on through empty pages, pausing after a while", async () => {
    const list = browser({ pagesPerLoad: 10 });
    await list.apply({ track: 1, packetIds: [5] });
    expect([list.state.rows.length, list.state.status, list.state.next?.segment]).toEqual([0, "paused", 40]);
    while (list.state.status === "paused") await list.more();
    expect(list.state.rows.map((row) => row.ref.segment)).toEqual([RARE_SEGMENT]);
    expect(list.state.status).toBe("more");
    while (list.state.status !== "done") await list.more();
    expect(list.state.rows).toHaveLength(1);
  });

  test("lists a time range to the millisecond", async () => {
    const list = browser();
    await list.apply({ track: 1, packetIds: [], fromNanos: 5e9, toNanos: 5e9 + 1e6 });
    expect(list.state.rows.map((row) => row.elapsedNanos)).toEqual([5_001_234_567]);
  });

  test("keeps a bounded number of packets", async () => {
    const list = browser({ rows: 150 });
    await list.apply({ track: 1, packetIds: [] });
    await list.more();
    expect([list.state.rows.length, list.state.status]).toEqual([150, "full"]);
  });

  test("keeps what it has when a page fails, and can try again", async () => {
    let fail = false;
    const list = browser({}, {
      ...source,
      packets: async (query) => {
        if (fail) throw new Error("the packets cannot be read");
        return page(query);
      },
    });
    await list.apply({ track: 1, packetIds: [] });
    fail = true;
    await list.more();
    expect([list.state.rows.length, list.state.status, list.state.error]).toEqual([100, "failed", "the packets cannot be read"]);
    fail = false;
    await list.more();
    expect(list.state.rows).toHaveLength(200);
  });

  test("drops answers for an earlier filter, selection or search", async () => {
    const list = browser();
    const first = list.apply({ track: 1, packetIds: [] });
    const second = list.apply({ track: 2, packetIds: [] });
    await Promise.all([first, second]);
    expect(list.state.rows.every((row) => row.ref.track === 2)).toBeTrue();

    const old = list.select(list.state.rows[0]!.ref);
    await Promise.all([old, list.select(list.state.rows[1]!.ref)]);
    expect(list.state.detail?.summary.ref).toEqual(list.state.rows[1]!.ref);

    const stopped = list.apply({ track: 1, packetIds: [] });
    list.stop();
    await stopped;
    expect([list.state.rows.length, list.state.status]).toEqual([0, "paused"]);
  });
});

describe("inspection controller", () => {
  function connection() {
    let end: (reason: InspectorEnd) => void;
    const inspector: Inspector = {
      ...source,
      ended: new Promise((resolve) => (end = resolve)),
      overview: async () => overview,
      close: () => end("CLOSED"),
    };
    return { inspector, end: (reason: InspectorEnd) => end(reason) };
  }

  test("opens with the first track that has packets and keeps them after the end", async () => {
    const first = connection();
    const second = connection();
    const connections = [first, second];
    const controller = new InspectionController(async () => connections.shift()!.inspector);
    await controller.connect();
    expect(controller.state.phase).toBe("open");
    expect(controller.browser.state.filter?.track).toBe(1);

    first.end("CONNECTION_LOST");
    await Bun.sleep(0);
    expect([controller.state.phase, controller.canReconnect]).toEqual(["ended", true]);
    expect(controller.browser.state.rows).toHaveLength(100);

    await controller.connect();
    expect(controller.state.phase).toBe("open");
    await controller.browser.more();
    expect(controller.browser.state.rows).toHaveLength(200);
  });

  test("says why it could not connect", async () => {
    const controller = new InspectionController(async () => {
      throw new InspectorError("There is no such inspection.", "UNKNOWN_SESSION");
    });
    await controller.connect();
    expect(controller.state).toMatchObject({ phase: "ended", end: "UNKNOWN_SESSION", message: "There is no such inspection." });
    expect(controller.canReconnect).toBeFalse();
  });
});

describe("positions", () => {
  test("are shown and read to the millisecond", () => {
    expect(precise(206_050_999_999)).toBe("3:26.050");
    expect(parsePosition("3:26.05")).toBe(206_050 * 1e6);
    expect(parsePosition("90")).toBe(90e9);
    expect(parsePosition("1:02:03")).toBe(3723e9);
    for (const wrong of ["", "x", "1:99", "1:99:00", "-1", "1.2345"]) expect(parsePosition(wrong)).toBeUndefined();
  });
});

describe("fields", () => {
  const tree = detail({ track: 1, segment: 0, frame: 0 }).fields!;

  test("are searched with the way to each match", () => {
    expect(search(tree, "")).toBe(tree);
    const found = search(tree, "serializer")!;
    expect(found.children.map((child) => child.name)).toEqual(["packedItems"]);
    expect(found.children[0]!.children[0]!.children.map((child) => child.name)).toEqual(["serializer"]);
    expect(search(tree, "position")!.children[0]!.children).toHaveLength(3);
    expect(search(tree, "nothing like this")).toBeUndefined();
  });

  test("show their bytes", () => {
    const dump = hexDump(new TextEncoder().encode("Hello, replay inspector"));
    expect(dump.split("\n")).toHaveLength(2);
    expect(dump).toContain("000010");
    expect(dump).toContain("Hello, replay in");
  });
});
