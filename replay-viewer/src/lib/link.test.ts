import { describe, expect, test } from "bun:test";
import { join } from "node:path";
import { openEnvelope } from "./envelope";
import { fetchReport, parseLink, reportUrl } from "./link";
import { parse, readFile } from "./load";

// Written by the Java side (ReportEnvelope), which also opens it in its tests.
const fixtures = join(import.meta.dir, "..", "fixtures");
const sealed = new Uint8Array(await Bun.file(join(fixtures, "sample.replayreport")).arrayBuffer());
const key = (await Bun.file(join(fixtures, "sample.replayreport.key")).text()).trim();

describe("envelope", () => {
  test("opens a report sealed by the server", async () => {
    const loaded = parse("sample", await openEnvelope(sealed, key));
    expect(loaded.kind).toBe("report");
  });

  test("a dropped report file asks for its key", async () => {
    expect((await readFile(new File([sealed], "x.replayreport"))).kind).toBe("sealed");
  });

  test("names what is wrong", async () => {
    const wrong = key.startsWith("A") ? `B${key.slice(1)}` : `A${key.slice(1)}`;
    expect(openEnvelope(sealed, wrong)).rejects.toThrow("does not open");
    expect(openEnvelope(sealed, "short")).rejects.toThrow("43 characters");
    const newer = sealed.slice();
    newer[4] = 2;
    expect(openEnvelope(newer, key)).rejects.toThrow("version 2");
    expect(openEnvelope(new Uint8Array([1, 2, 3]), key)).rejects.toThrow("not a replay report");
  });
});

describe("report links", () => {
  test("read only the link the server writes", () => {
    expect(parseLink(`#/r/aBc-1_2?k=${key}`)).toEqual({ id: "aBc-1_2", key });
    expect(parseLink("#/overview")).toBeUndefined();
    expect(parseLink(`#/r/../x?k=${key}`)).toBeUndefined();
    expect(parseLink(`#/r/https://evil.example?k=${key}`)).toBeUndefined();
  });

  test("fetch from the configured store only", async () => {
    expect(reportUrl({ bytebinUrl: "https://bytes.example/" }, "abc")).toBe("https://bytes.example/abc");
    expect(() => reportUrl({}, "abc")).toThrow("no report store");

    const requested: string[] = [];
    const server = (async (url: string) => {
      requested.push(url);
      return url === "./viewer-config.json"
        ? Response.json({ bytebinUrl: "https://bytes.example" })
        : new Response(sealed);
    }) as unknown as typeof fetch;
    expect(parse("linked", await fetchReport({ id: "abc", key }, server)).kind).toBe("report");
    expect(requested).toEqual(["./viewer-config.json", "https://bytes.example/abc"]);
  });

  test("say when the store no longer has the report", async () => {
    const server = (async (url: string) => url === "./viewer-config.json"
      ? Response.json({ bytebinUrl: "https://bytes.example" })
      : new Response(null, { status: 404 })) as unknown as typeof fetch;
    expect(fetchReport({ id: "abc", key }, server)).rejects.toThrow("no such report");
  });
});
