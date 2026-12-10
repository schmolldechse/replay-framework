/** The group's value after one item was checked or unchecked. */
export function withItem(value: readonly string[], item: string, checked: boolean): string[] {
	if (!checked) return value.filter((entry) => entry !== item);
	return value.includes(item) ? [...value] : [...value, item];
}
