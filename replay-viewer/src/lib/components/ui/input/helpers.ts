/** One `aria-describedby` out of several ids and id lists, without repeats. */
export function describedBy(...lists: (string | null | undefined | false)[]): string | undefined {
	const ids = lists.flatMap((list) => (list ? list.split(/\s+/).filter(Boolean) : []));
	return [...new Set(ids)].join(" ") || undefined;
}
