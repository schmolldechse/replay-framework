// How the editor words fields and what changed about them.
import type { HistoryRevision, Proposal } from "../generated/editor";
import { DESCRIPTION, TITLE } from "./form";
import { type Change, changes, parse } from "./value";

/** A field as the person calls it; registered keys are their own name. */
export const fieldName = (field: string) => (field === TITLE ? "Title" : field === DESCRIPTION ? "Description" : field);

/** Title and description are plain text, compared as a whole. */
const plain = (field: string, before?: string, after?: string): Change[] =>
	before === after ? [] : [{ path: fieldName(field), before, after }];

const tree = (field: string, before?: string, after?: string): Change[] =>
	changes(before === undefined ? undefined : parse(before), after === undefined ? undefined : parse(after), field);

export const proposalChanges = (proposal: Proposal): Change[] =>
	proposal.changes.flatMap(({ field, before, after }) =>
		field === TITLE || field === DESCRIPTION ? plain(field, before, after) : tree(field, before, after)
	);

/** What a revision changed compared with the one before it. */
export function revisionChanges(older: HistoryRevision, revision: HistoryRevision): Change[] {
	const keys = [...new Set([...Object.keys(older.values), ...Object.keys(revision.values)])];
	return [
		...plain(TITLE, older.title, revision.title),
		...plain(DESCRIPTION, older.description, revision.description),
		...keys.flatMap((key) => tree(key, older.values[key], revision.values[key]))
	];
}
