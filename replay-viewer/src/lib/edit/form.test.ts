import { describe, expect, test } from "bun:test";
import { sampleEditor } from "../../../testing/sample-editor";
import {
  addValue, DESCRIPTION, dirty, draft, newForm, rebase, removeValue, reset, rows, setTitle, setValue, take, TITLE, tooLarge,
} from "./form";

const fresh = () => {
  const server = sampleEditor();
  return { server, form: newForm(server.overview()) };
};
const row = (form: ReturnType<typeof newForm>, key: string) => rows(form).find((entry) => entry.key === `example:${key}`)!;

describe("editor form", () => {
  test("shows strings as text and everything else as it is stored", () => {
    const { form } = fresh();
    expect(row(form, "category").text).toBe("tournament");
    expect(row(form, "seed").text).toBe("9007199254740993");
    expect(row(form, "mode").text).toBeUndefined();
    expect(dirty(form)).toBeFalse();
    expect(draft(form)).toBeUndefined();
  });

  test("proposes only what changed, large numbers untouched", () => {
    let { form } = fresh();
    form = setValue(form, "example:category", "tournament");
    form = setValue(form, "example:seed", "9007199254740995");
    form = addValue(form, "example:mode");
    form = removeValue(form, "example:ranked");
    form = setTitle(form, "Grand final");
    expect(draft(form)).toEqual({
      revision: 60,
      title: "Grand final",
      set: { "example:seed": "9007199254740995", "example:mode": '"SOLO"' },
      remove: ["example:ranked"],
    });
  });

  test("holds back what cannot be read", () => {
    let { form } = fresh();
    form = setValue(form, "example:seed", "twelve");
    expect(row(form, "seed").problem).toContain("number");
    expect(draft(form)).toBeUndefined();
    form = setValue(reset(form, "example:seed"), "example:match", "{map:");
    expect(row(form, "match").problem).toContain("JSON");
    expect(draft(setTitle(reset(form, "example:match"), "  "))).toBeUndefined();
  });

  test("lays edits over a newer state and marks what moved there", () => {
    let { server, form } = fresh();
    form = setTitle(form, "Mine");
    form = setValue(form, "example:category", "mine");
    server.interfere("Theirs");
    const next = rebase(form, server.overview());
    expect([next.title, next.base.title, next.base.revision]).toEqual(["Mine", "Theirs", 61]);
    expect(next.moved).toEqual([TITLE]);
    expect(row(next, "category").text).toBe("mine");
    expect(reset(next, TITLE).moved).toEqual([]);
  });

  test("shows a newer state where nothing was edited", () => {
    const { server, form } = fresh();
    server.interfere("Theirs");
    const next = rebase(form, server.overview());
    expect([next.moved, dirty(next)]).toEqual([[], false]);
  });

  test("is done with edits that were written, and keeps later ones", () => {
    let { server, form } = fresh();
    form = setValue(form, "example:match", '{ "map": "keep" }');
    const sent = form;
    server.propose(draft(sent)!);
    server.confirm();
    form = setTitle(form, "Typed while waiting");
    const next = rebase(form, server.overview(), sent);
    expect(draft(next)).toEqual({ revision: 61, title: "Typed while waiting" });
    expect(next.moved).toEqual([]);
  });

  test("takes an earlier revision without touching what cannot be read", () => {
    const { server, form } = fresh();
    const oldest = server.history(2).revisions[0]!;
    const taken = take(form, { ...oldest, unreadable: ["example:seed"], description: "Then" });
    expect(draft(taken)).toEqual({
      revision: 60,
      title: "Final, draft 1",
      description: "Then",
      set: { "example:category": '"scrim"' },
      remove: ["example:ranked", "example:match"],
    });
    expect(row(taken, "seed").changed).toBeFalse();
    expect(taken.moved).not.toContain(DESCRIPTION);
  });

  test("knows what the relay would not pass", () => {
    expect(tooLarge({ revision: 0, description: "x".repeat(70_000) })).toBeTrue();
    expect(tooLarge({ revision: 0, title: "short" })).toBeFalse();
  });
});
