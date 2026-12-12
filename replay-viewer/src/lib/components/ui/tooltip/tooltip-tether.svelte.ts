import { untrack } from "svelte";
import type { TooltipState } from "./types.ts";

export interface TooltipTriggerEntry<Payload> {
	readonly id: string;
	readonly element: HTMLElement;
	readonly payload: Payload | undefined;
}

/** What a trigger asks of the root it belongs to. */
export interface TooltipController {
	stateOf(id: string): TooltipState;
	describedBy(id: string): string | undefined;
	enter(id: string): void;
	leave(): void;
	press(): void;
	focus(id: string, element: Element): void;
	blur(next: EventTarget | null): void;
	removed(id: string): void;
}

/** The link between a root and its triggers, which need not be inside it. */
export class TooltipTether<Payload = unknown> {
	triggers = $state.raw<TooltipTriggerEntry<Payload>[]>([]);
	controller = $state.raw<TooltipController>();

	/** Returns the removal, for an attachment's cleanup. */
	add(entry: TooltipTriggerEntry<Payload>): () => void {
		// Untracked: an attachment that adds must not re-run when the list changes.
		this.triggers = [...untrack(() => this.triggers), entry];
		return () => {
			this.triggers = untrack(() => this.triggers).filter((other) => other !== entry);
			untrack(() => this.controller?.removed(entry.id));
		};
	}
}

export function createTether<Payload = unknown>(): TooltipTether<Payload> {
	return new TooltipTether<Payload>();
}
