import type { TabsEntry, TabsOrientation } from "./types.ts";

/**
 * The tab that is shown: `value` if an enabled tab has it, else the first
 * enabled one. While every tab is disabled, `value` keeps its place.
 */
export function selectedTab(tabs: readonly TabsEntry[], value: string | undefined): string | undefined {
	const wanted = tabs.find((tab) => tab.value === value);
	if (wanted && !wanted.disabled) return value;
	return (tabs.find((tab) => !tab.disabled) ?? wanted ?? tabs[0])?.value;
}

/** Where a key leads from `current`, or `null` if the key does not move. */
export function targetIndex(
	key: string,
	orientation: TabsOrientation,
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

/** Part of an element id that stands for any value, spaces included. */
export function idSegment(value: string): string {
	return Array.from(value, (character) => character.codePointAt(0)!.toString(36)).join("-");
}

/** Mistakes in how tabs and panels are put together, for the console. */
export function compositionProblems(
	tabs: readonly TabsEntry[],
	panels: readonly string[],
	value: string | undefined
): string[] {
	const problems: string[] = [];
	const names = tabs.map((tab) => tab.value);
	const repeated = (list: readonly string[]) => new Set(list.filter((entry, index) => list.indexOf(entry) !== index));

	for (const name of repeated(names)) problems.push(`Two TabsTrigger have the value "${name}".`);
	for (const name of repeated(panels)) problems.push(`Two TabsPanel have the value "${name}".`);
	for (const name of new Set(names)) {
		if (!panels.includes(name)) problems.push(`TabsTrigger "${name}" has no TabsPanel.`);
	}
	for (const name of new Set(panels)) {
		if (!names.includes(name)) problems.push(`TabsPanel "${name}" has no TabsTrigger.`);
	}
	if (value !== undefined && tabs.length > 0 && selectedTab(tabs, value) !== value) {
		problems.push(`TabsRoot value "${value}" has no enabled TabsTrigger; another tab is shown.`);
	}
	return problems;
}
