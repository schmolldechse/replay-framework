import { afterAll, describe, expect, test } from "bun:test";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createHandler } from "./server";

const base = await mkdtemp(join(tmpdir(), "viewer-"));
await Bun.write(join(base, "dist", "index.html"), "<title>viewer</title>");
await Bun.write(join(base, "dist", "assets", "app.js"), "1");
await Bun.write(join(base, "secret.txt"), "secret");
afterAll(() => rm(base, { recursive: true, force: true }));

const handle = createHandler({ dist: join(base, "dist"), bytebinUrl: "https://bytes.example/store" });
const get = (path: string) => handle(new Request(`http://viewer${path}`));

describe("viewer server", () => {
  test("serves the page and the configured store", async () => {
    expect(await (await get("/")).text()).toContain("viewer");
    expect(await (await get("/viewer-config.json")).json()).toEqual({ bytebinUrl: "https://bytes.example/store" });
    expect((await get("/assets/app.js")).headers.get("Cache-Control")).toContain("immutable");
  });

  test("lets the page connect to itself and the store only", async () => {
    const policy = (await get("/")).headers.get("Content-Security-Policy")!;
    expect(policy).toContain("connect-src 'self' https://bytes.example;");
    expect((await get("/")).headers.get("Referrer-Policy")).toBe("no-referrer");
  });

  test("serves nothing outside the build", async () => {
    for (const path of ["/%2e%2e%2fsecret.txt", "/..%5csecret.txt", "/missing"]) {
      expect((await get(path)).status).toBe(404);
    }
    expect((await handle(new Request("http://viewer/", { method: "POST" }))).status).toBe(405);
  });
});
