// The form of the editor: what the server holds, what the person changed on
// top of it, and what of that is worth proposing. Values of custom keys are
// JSON text all the way, so no large number is rounded.
import type { Draft, EditorField, EditorOverview, HistoryRevision } from "../generated/editor";

/** What the person did to a custom value: typed one, or took it away. */
export type ValueEdit = { text: string } | { removed: true };

export interface Form {
  /** The metadata as the server last showed it. */
  base: EditorOverview;
  title?: string;
  description?: string;
  /** By key; only what the person touched. */
  values: Record<string, ValueEdit>;
  /** Fields that changed on the server since the person began to edit. */
  moved: string[];
}

export type Input = "STRING" | "NUMBER" | "BOOLEAN" | "ENUM" | "JSON";

/** One custom value as the form shows it. */
export interface Row {
  key: string;
  input: Input;
  options: string[];
  /** What the input holds; undefined while the replay is to have no value. */
  text?: string;
  changed: boolean;
  /** The server held a value, and the form takes it away. */
  removed: boolean;
  problem?: string;
}

export const TITLE = "title";
export const DESCRIPTION = "description";
/** A proposal larger than this would not pass the relay. */
export const MAX_DRAFT_BYTES = 64 * 1024;

const NUMBER = /^-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?$/;

export const newForm = (base: EditorOverview): Form => ({ base, values: {}, moved: [] });

export const title = (form: Form) => form.title ?? form.base.title;

export const description = (form: Form) => form.description ?? form.base.description;

export const titleProblem = (form: Form) => (title(form).trim() ? undefined : "The title must not be blank.");

function parsed(json: string): unknown {
  try {
    return JSON.parse(json);
  } catch {
    return undefined;
  }
}

/** The input a field gets: its kind, unless its value is not of that form. */
function inputOf(field: EditorField): Input {
  if (field.value === undefined) return field.kind;
  if (field.kind === "STRING" && typeof parsed(field.value) !== "string") return "JSON";
  if (field.kind === "NUMBER" && !NUMBER.test(field.value)) return "JSON";
  if (field.kind === "BOOLEAN" && field.value !== "true" && field.value !== "false") return "JSON";
  if (field.kind === "ENUM" && !field.options.includes(field.value)) return "JSON";
  return field.kind;
}

/** What an input shows for a stored value. */
const shown = (input: Input, json: string): string => (input === "STRING" ? String(parsed(json)) : json);

/** The JSON text of what an input holds, or what is wrong with it. */
export function encode(input: Input, options: string[], text: string): { json: string } | { problem: string } {
  switch (input) {
    case "STRING":
      return { json: JSON.stringify(text) };
    case "NUMBER":
      return NUMBER.test(text.trim()) ? { json: text.trim() } : { problem: "Enter a number, such as 42 or -1.5." };
    case "BOOLEAN":
      return text === "true" || text === "false" ? { json: text } : { problem: "Choose true or false." };
    case "ENUM":
      return options.includes(text) ? { json: text } : { problem: "Choose one of the values." };
    case "JSON": {
      const value = parsed(text);
      if (value === undefined) return { problem: "This is not valid JSON." };
      return value === null ? { problem: "A value cannot be null; remove it instead." } : { json: text.trim() };
    }
  }
}

function row(field: EditorField, edit: ValueEdit | undefined): Row {
  const input = inputOf(field);
  const stored = field.value === undefined ? undefined : shown(input, field.value);
  const base = { key: field.key, input, options: field.options };
  if (!edit) return { ...base, text: stored, changed: false, removed: false };
  if ("removed" in edit) {
    const removed = stored !== undefined;
    return { ...base, changed: removed, removed };
  }
  const encoded = encode(input, field.options, edit.text);
  const same = stored !== undefined && (input === "STRING" ? edit.text === stored : edit.text.trim() === stored);
  return {
    ...base,
    text: edit.text,
    changed: !same,
    removed: false,
    problem: "problem" in encoded && !same ? encoded.problem : undefined,
  };
}

export const rows = (form: Form): Row[] => form.base.fields.map((field) => row(field, form.values[field.key]));

export const titleChanged = (form: Form) => title(form) !== form.base.title;

export const descriptionChanged = (form: Form) => description(form) !== form.base.description;

export const dirty = (form: Form) => titleChanged(form) || descriptionChanged(form) || rows(form).some((entry) => entry.changed);

/** What to propose; undefined while nothing changed or something is wrong. */
export function draft(form: Form): Draft | undefined {
  const entries = rows(form);
  if (!dirty(form) || titleProblem(form) || entries.some((entry) => entry.problem)) return undefined;
  const made: Draft = { revision: form.base.revision };
  if (titleChanged(form)) made.title = title(form);
  if (descriptionChanged(form)) made.description = description(form);
  const set: Record<string, string> = {};
  const remove: string[] = [];
  for (const entry of entries) {
    if (!entry.changed) continue;
    if (entry.removed) remove.push(entry.key);
    else {
      const encoded = encode(entry.input, entry.options, entry.text!);
      if ("json" in encoded) set[entry.key] = encoded.json;
    }
  }
  if (Object.keys(set).length) made.set = set;
  if (remove.length) made.remove = remove;
  return made;
}

export const tooLarge = (made: Draft) => new TextEncoder().encode(JSON.stringify(made)).length > MAX_DRAFT_BYTES;

export const setTitle = (form: Form, value: string): Form => ({ ...form, title: value });

export const setDescription = (form: Form, value: string): Form => ({ ...form, description: value });

export const setValue = (form: Form, key: string, text: string): Form => ({ ...form, values: { ...form.values, [key]: { text } } });

export const removeValue = (form: Form, key: string): Form => ({ ...form, values: { ...form.values, [key]: { removed: true } } });

/** Gives a key without a value an input to fill in. */
export function addValue(form: Form, key: string): Form {
  const field = form.base.fields.find((entry) => entry.key === key);
  if (!field) return form;
  if (field.value !== undefined) return reset(form, key);
  const initial = field.kind === "BOOLEAN" ? "false" : field.kind === "ENUM" ? (field.options[0] ?? "") : "";
  return setValue(form, key, initial);
}

/** Puts one field back to what the server holds. */
export function reset(form: Form, field: string): Form {
  const moved = form.moved.filter((name) => name !== field);
  if (field === TITLE) return { ...form, title: undefined, moved };
  if (field === DESCRIPTION) return { ...form, description: undefined, moved };
  const { [field]: _, ...values } = form.values;
  return { ...form, values, moved };
}

/** Takes an earlier revision into the form. Nothing is saved by this, and unreadable values stay as they are. */
export function take(form: Form, revision: HistoryRevision): Form {
  const values: Record<string, ValueEdit> = {};
  for (const field of form.base.fields) {
    if (revision.unreadable.includes(field.key)) continue;
    const then = revision.values[field.key];
    if (then !== undefined) values[field.key] = { text: shown(inputOf(field), then) };
    else if (field.value !== undefined) values[field.key] = { removed: true };
  }
  return settle({ ...form, title: revision.title, description: revision.description, values });
}

/** Forgets edits that say what the server holds anyway. */
function settle(form: Form): Form {
  const values = Object.fromEntries(rows(form).filter((entry) => entry.changed).map((entry) => [entry.key, form.values[entry.key]!]));
  return {
    ...form,
    title: titleChanged(form) ? form.title : undefined,
    description: descriptionChanged(form) ? form.description : undefined,
    values,
  };
}

/**
 * Lays the person's edits over a newer state of the server. Fields that
 * changed there are marked. `written` names edits that this very state holds
 * now, so they are done with, however the server wrote them down.
 */
export function rebase(form: Form, base: EditorOverview, written?: Form): Form {
  const before = new Map(form.base.fields.map((field) => [field.key, field.value]));
  const changed = [
    ...(form.base.title === base.title ? [] : [TITLE]),
    ...(form.base.description === base.description ? [] : [DESCRIPTION]),
    ...base.fields.filter((field) => before.get(field.key) !== field.value).map((field) => field.key),
  ];
  const next: Form = { ...form, base, values: { ...form.values } };
  const done: string[] = [];
  if (written) {
    if (written.title !== undefined && next.title === written.title) {
      next.title = undefined;
      done.push(TITLE);
    }
    if (written.description !== undefined && next.description === written.description) {
      next.description = undefined;
      done.push(DESCRIPTION);
    }
    for (const [key, edit] of Object.entries(written.values)) {
      if (next.values[key] !== edit) continue;
      delete next.values[key];
      done.push(key);
    }
  }
  const moved = [...new Set([...form.moved, ...changed])].filter((field) => !done.includes(field));
  const settled = settle(next);
  // A form without edits, before or after, simply shows the newer state.
  return { ...settled, moved: dirty(form) && dirty(settled) ? moved : [] };
}
