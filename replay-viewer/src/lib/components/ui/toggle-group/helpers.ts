import type { ToggleGroupEntry, ToggleGroupOrientation, ToggleGroupType } from "./types.ts";

export type ToggleGroupValue = string | string[] | undefined;

export function isPressed(value: ToggleGroupValue, item: string): boolean {
	return Array.isArray(value) ? value.includes(item) : value === item;
}

/**
 * The value after the user pressed `item`, or `null` if nothing changes. With
 * several items, the value follows the order of the items in the group.
 */
export function toggled(
	type: ToggleGroupType,
	value: ToggleGroupValue,
	item: string,
	selectionRequired: boolean,
	order: readonly string[]
): { value: ToggleGroupValue } | null {
	const pressed = isPressed(value, item);
	if (type === "single") {
		if (pressed && selectionRequired) return null;
		return { value: pressed ? undefined : item };
	}

	const current = Array.isArray(value) ? value : [];
	if (pressed && selectionRequired && current.length === 1) return null;
	const next = pressed ? current.filter((entry) => entry !== item) : [...current, item];
	const position = (entry: string) => (order.includes(entry) ? order.indexOf(entry) : order.length);
	return { value: next.sort((left, right) => position(left) - position(right)) };
}

/**
 * The one item that Tab reaches: where the user was last, else the first
 * pressed item, else the first. Disabled items are never it.
 */
export function tabStop(
	items: readonly ToggleGroupEntry[],
	focused: string | undefined,
	value: ToggleGroupValue
): string | undefined {
	const enabled = items.filter((item) => !item.disabled);
	return (enabled.find((item) => item.value === focused) ?? enabled.find((item) => isPressed(value, item.value)) ?? enabled[0])
		?.value;
}

/** Where a key leads from `current`, or `null` if the key does not move. */
export function targetIndex(
	key: string,
	orientation: ToggleGroupOrientation,
	rightToLeft: boolean,
	current: number,
	count: number,
	loop: boolean
): number | null {
	if (count === 0) return null;
	if (key === "Home") return 0;
	if (key === "End") return count - 1;

	const [back, forward] =
		orientation === "vertical"
			? ["ArrowUp", "ArrowDown"]
			: rightToLeft
				? ["ArrowRight", "ArrowLeft"]
				: ["ArrowLeft", "ArrowRight"];
	if (key !== back && key !== forward) return null;

	const next = current + (key === forward ? 1 : -1);
	if (loop) return (next + count) % count;
	return Math.min(Math.max(next, 0), count - 1);
}
