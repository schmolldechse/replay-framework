import { getContext, setContext } from "svelte";
import type { SliderOrientation, SliderTickItem } from "./types.ts";

export interface SliderContext {
	readonly orientation: SliderOrientation;
	readonly disabled: boolean;
	readonly min: number;
	readonly max: number;
	/** The values of the thumbs. */
	readonly thumbs: number[];
	readonly tickItems: SliderTickItem[];
	/** The thumb that is dragged or has the focus. */
	readonly active: number | undefined;
	/** The CSS declaration that puts a part at a value. */
	place(value: number): string;
	/** The CSS declarations of the stretch that is chosen. */
	range(): string;
	/** Whether a tick lies in the chosen stretch. */
	covers(value: number): boolean;
	setThumb(index: number, element: HTMLElement | undefined): void;
	setActive(index: number | undefined): void;
	keydown(index: number, event: KeyboardEvent): void;
}

const SLIDER_KEY = Symbol("ReplayViewerSlider");

export function setSliderContext(context: SliderContext): void {
	setContext(SLIDER_KEY, context);
}

export function getSliderContext(part: string): SliderContext {
	const context = getContext<SliderContext | undefined>(SLIDER_KEY);
	if (!context) throw new Error(`${part} must be rendered inside SliderRoot.`);
	return context;
}
