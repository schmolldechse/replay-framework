import { expect, test } from "bun:test";
import { fetchReport, MAX_REPORT_BYTES, storeUrl } from "./store";

const store = new URL("https://store.example/base/");

test("only a plain http or https address is a store", () => {
  expect(storeUrl("https://store.example")?.origin).toBe("https://store.example");
  expect(storeUrl(undefined)).toBeUndefined();
  expect(storeUrl("")).toBeUndefined();
  expect(storeUrl("ftp://store.example")).toBeUndefined();
  expect(storeUrl("https://user:secret@store.example")).toBeUndefined();
  expect(storeUrl("https://store.example/?x=1")).toBeUndefined();
});

test("a report is fetched from below the store's path", async () => {
  let asked = "";
  const fetcher = (async (address: URL) => {
    asked = address.toString();
    return new Response(new Uint8Array([1, 2, 3]));
  }) as unknown as typeof fetch;
  const result = await fetchReport(store, "abcd1234", fetcher);
  expect(asked).toBe("https://store.example/base/abcd1234");
  expect(result.ok && [...result.bytes]).toEqual([1, 2, 3]);
});

test("an id that is not one never reaches the store", async () => {
  const fetcher = (() => { throw new Error("asked"); }) as unknown as typeof fetch;
  expect(await fetchReport(store, "../admin", fetcher)).toMatchObject({ ok: false, status: 404 });
});

test("the store's answers map to ours", async () => {
  const answer = (response: Response | Error) => (async () => { if (response instanceof Error) throw response; return response; }) as unknown as typeof fetch;
  expect(await fetchReport(store, "abcd", answer(new Response("", { status: 404 })))).toMatchObject({ status: 404 });
  expect(await fetchReport(store, "abcd", answer(new Response("", { status: 500 })))).toMatchObject({ status: 502 });
  expect(await fetchReport(store, "abcd", answer(new Error("down")))).toMatchObject({ status: 502 });
  const large = new Response("x", { headers: { "content-length": String(MAX_REPORT_BYTES + 1) } });
  expect(await fetchReport(store, "abcd", answer(large))).toMatchObject({ status: 413 });
});
