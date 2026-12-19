import { describe, expect, test } from "bun:test";
import { computePlacement, dismissedLayer, type PlacementOptions } from "./helpers.ts";

describe("dismissedLayer", () => {
	test("closes the topmost dialog", () => {
		expect(dismissedLayer(["close", "close"])).toBe(1);
	});

	test("an ignoring dialog keeps the ones below open", () => {
		expect(dismissedLayer(["close", "ignore"])).toBeUndefined();
	});

	test("a deferring dialog hands over to the one below", () => {
		expect(dismissedLayer(["close", "defer-otherwise-ignore"])).toBe(0);
		expect(dismissedLayer(["ignore", "defer-otherwise-close"])).toBeUndefined();
	});

	test("a deferring dialog with nothing below follows its fallback", () => {
		expect(dismissedLayer(["defer-otherwise-close"])).toBe(0);
		expect(dismissedLayer(["defer-otherwise-ignore"])).toBeUndefined();
		expect(dismissedLayer([])).toBeUndefined();
	});
});

describe("computePlacement", () => {
	const viewport = { width: 800, height: 600 };
	const size = { width: 300, height: 200 };
	const options: PlacementOptions = { side: "bottom", align: "start", sideOffset: 8, collisionPadding: 12 };
	const near = { x: 100, y: 100, width: 80, height: 36 };

	test("sits below the trigger at its start", () => {
		expect(computePlacement(near, size, viewport, options)).toMatchObject({ x: 100, y: 144, side: "bottom" });
	});

	test("flips to the side with more room", () => {
		const placement = computePlacement({ ...near, y: 500 }, size, viewport, options);
		expect(placement).toMatchObject({ y: 292, side: "top" });
	});

	test("stays inside the viewport along the alignment", () => {
		expect(computePlacement({ ...near, x: 700 }, size, viewport, options).x).toBe(488);
	});

	test("is cut down to the room on its side", () => {
		expect(computePlacement(near, { width: 300, height: 900 }, viewport, options).maxHeight).toBe(444);
	});

	test("goes below or above when neither side has room", () => {
		const narrow = { width: 320, height: 600 };
		const placement = computePlacement(near, size, narrow, { ...options, side: "left" });
		expect(placement).toMatchObject({ x: 12, y: 144, side: "bottom" });
		expect(computePlacement({ ...near, y: 500 }, size, narrow, { ...options, side: "right" }).side).toBe("top");
	});

	test("goes beside the trigger", () => {
		const placement = computePlacement(near, size, viewport, { ...options, side: "right", align: "center" });
		expect(placement).toMatchObject({ x: 188, y: 18, side: "right" });
	});
});
