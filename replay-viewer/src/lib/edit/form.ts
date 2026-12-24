// The form of the editor: what the server holds, what the person changed on
// top of it, and what of that is worth proposing. A value of a custom key is
// held as the tree of its parts, with numbers as their text.
import type { Draft, EditorField, EditorOverview, HistoryRevision } from "../generated/editor";
import { fitsMarkers, isMarkerShape, markerProblems } from "./markers";
import { type Definitions, definitions, fits, initial, type Problem, problems, resolve, type Shape } from "./shape";
import { parse, type Path, same, type Value, withValue, write } from "./value";

/**
 * What the person did to a custom value: changed it, or took it away. While it
 * is edited as JSON, the text is what counts, and the value is absent as long
 * as the text is none.
 */
export type ValueEdit = { value: Value } | { json: string; value?: Value } | { removed: true };

export interface Form {
	/** The metadata as the server last showed it. */
	base: EditorOverview;
	title?: string;
	description?: string;
	/** By key, only what the person touched. */
	values: Record<string, ValueEdit>;
	/** Fields that changed on the server since the person began to edit. */
	moved: string[];
}

/** One custom value as the form shows it. */
export interface Row {
	key: string;
	shape: Shape;
	known: Definitions;
	/** What the form holds, absent without a value and for text that is no JSON. */
	value?: Value;
	/** What the server holds. */
	stored?: Value;
	/** The text, while the value is edited as JSON. */
	json?: string;
	/** There are no fields for this value, only JSON. */
	jsonOnly: boolean;
	changed: boolean;
	/** The server held a value, and the form takes it away. */
	removed: boolean;
	problems: Problem[];
}

export const TITLE = "title";
export const DESCRIPTION = "description";
/** A proposal larger than this would not pass the relay. */
export const MAX_DRAFT_BYTES = 64 * 1024;

const INVALID = "This is not valid JSON.";

export const newForm = (base: EditorOverview): Form => ({ base, values: {}, moved: [] });

export const title = (form: Form) => form.title ?? form.base.title;

export const description = (form: Form) => form.description ?? form.base.description;

export const titleProblem = (form: Form) => (title(form).trim() ? undefined : "The title must not be blank.");

function row(field: EditorField, edit: ValueEdit | undefined): Row {
	const known = definitions(field.type);
	const shape = resolve(field.type, known);
	const stored = field.value === undefined ? undefined : parse(field.value);
	const removed = edit !== undefined && "removed" in edit;
	const value = !edit ? stored : "removed" in edit ? undefined : edit.value;
	let json = edit && "json" in edit ? edit.json : undefined;
	// The markers keep a kind the shape does not know, so the list is edited by marker.
	const markers = isMarkerShape(field.key, shape, known);
	const jsonOnly = shape.kind === "any" || (value !== undefined && !(markers ? fitsMarkers(value) : fits(shape, value, known)));
	if (jsonOnly && json === undefined && value !== undefined) json = write(value, "  ");
	const invalid = json !== undefined && value === undefined;
	const changed = removed ? stored !== undefined : edit !== undefined && (invalid || !same(value, stored));

	let found: Problem[] = [];
	if (changed && !removed) {
		if (value === undefined) found = [{ path: [], message: INVALID }];
		else if (value === null) found = [{ path: [], message: "A value cannot be null; remove it instead." }];
		else if (!jsonOnly) found = markers ? markerProblems(shape, value, known) : problems(shape, value, known);
	}
	return {
		key: field.key,
		shape,
		known,
		value,
		stored,
		json,
		jsonOnly,
		changed,
		removed: removed && stored !== undefined,
		problems: found
	};
}

export const rows = (form: Form): Row[] => form.base.fields.map((field) => row(field, form.values[field.key]));

export const titleChanged = (form: Form) => title(form) !== form.base.title;

export const descriptionChanged = (form: Form) => description(form) !== form.base.description;

export const dirty = (form: Form) =>
	titleChanged(form) || descriptionChanged(form) || rows(form).some((entry) => entry.changed);

/** What to propose. Undefined while nothing changed or something is wrong. */
export function draft(form: Form): Draft | undefined {
	const entries = rows(form);
	if (!dirty(form) || titleProblem(form) || entries.some((entry) => entry.problems.length)) return undefined;
	const made: Draft = { revision: form.base.revision };
	if (titleChanged(form)) made.title = title(form);
	if (descriptionChanged(form)) made.description = description(form);
	const set: Record<string, string> = {};
	const remove: string[] = [];
	for (const entry of entries) {
		if (!entry.changed) continue;
		if (entry.removed) remove.push(entry.key);
		else set[entry.key] = write(entry.value!);
	}
	if (Object.keys(set).length) made.set = set;
	if (remove.length) made.remove = remove;
	return made;
}

export const tooLarge = (made: Draft) => new TextEncoder().encode(JSON.stringify(made)).length > MAX_DRAFT_BYTES;

export const setTitle = (form: Form, value: string): Form => ({ ...form, title: value });

export const setDescription = (form: Form, value: string): Form => ({ ...form, description: value });

const edited = (form: Form, key: string, edit: ValueEdit): Form => ({
	...form,
	values: { ...form.values, [key]: edit }
});

/** Replaces the part of a value at `path`, or takes it out when `next` is undefined. */
export function setValue(form: Form, key: string, path: Path, next: Value | undefined): Form {
	const held = rows(form).find((entry) => entry.key === key);
	if (!held) return form;
	if (!path.length) return next === undefined ? removeValue(form, key) : edited(form, key, { value: next });
	return held.value === undefined ? form : edited(form, key, { value: withValue(held.value, path, next) });
}

export const removeValue = (form: Form, key: string): Form => edited(form, key, { removed: true });

/** Gives a key without a value one to fill in. */
export function addValue(form: Form, key: string): Form {
	const field = form.base.fields.find((entry) => entry.key === key);
	if (!field) return form;
	if (field.value !== undefined) return reset(form, key);
	const known = definitions(field.type);
	const shape = resolve(field.type, known);
	return edited(form, key, shape.kind === "any" ? { json: "" } : { value: initial(shape, known) });
}

/** Switches a value to JSON text, or what the text says. */
export const setJson = (form: Form, key: string, json: string): Form => edited(form, key, { json, value: parse(json) });

/** Switches a value between its fields and JSON text. Text that is no JSON stays text. */
export function toggleJson(form: Form, key: string): Form {
	const held = rows(form).find((entry) => entry.key === key);
	if (!held || held.jsonOnly || held.value === undefined) return form;
	if (held.json === undefined) return edited(form, key, { json: write(held.value, "  "), value: held.value });
	return edited(form, key, { value: held.value });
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
		if (then !== undefined) values[field.key] = { value: parse(then)! };
		else if (field.value !== undefined) values[field.key] = { removed: true };
	}
	return settle({ ...form, title: revision.title, description: revision.description, values });
}

/** Removes edits that are equal to the value of the server. */
function settle(form: Form): Form {
	const values = Object.fromEntries(
		rows(form)
			.filter((entry) => entry.changed)
			.map((entry) => [entry.key, form.values[entry.key]!])
	);
	return {
		...form,
		title: titleChanged(form) ? form.title : undefined,
		description: descriptionChanged(form) ? form.description : undefined,
		values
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
		...base.fields.filter((field) => before.get(field.key) !== field.value).map((field) => field.key)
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
