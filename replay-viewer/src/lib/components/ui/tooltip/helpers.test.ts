import { expect, test } from "bun:test";
import { computePlacement, shouldDismiss, type PlacementOptions } from "./helpers.ts";

const boundary = { x: 0, y: 0, width: 400, height: 300 };
const anchor = { x: 180, y: 140, width: 40, height: 20 };
const size = { width: 100, height: 30 };
const options: PlacementOptions = {
	side: "top",
	sideOffset: 4,
	align: "center",
	alignOffset: 0,
	avoidCollisions: true,
	collisionPadding: 0,
	arrowPadding: 0,
	sticky: "partial",
	arrow: { width: 10, height: 5 }
};

test("centers above the anchor, past the arrow and the offset", () => {
	const placed = computePlacement(anchor, size, boundary, options);
	expect(placed).toMatchObject({ x: 150, y: 101, side: "top", arrowOffset: 45, detached: false });
	expect(placed.transformOrigin).toBe("50px 35px");
});

test("places on every side", () => {
	expect(computePlacement(anchor, size, boundary, { ...options, side: "bottom" })).toMatchObject({ x: 150, y: 169 });
	expect(computePlacement(anchor, size, boundary, { ...options, side: "left" })).toMatchObject({ x: 71, y: 135 });
	expect(computePlacement(anchor, size, boundary, { ...options, side: "right" })).toMatchObject({ x: 229, y: 135 });
});

test("aligns with the start or the end of the anchor", () => {
	expect(computePlacement(anchor, size, boundary, { ...options, align: "start" }).x).toBe(180);
	expect(computePlacement(anchor, size, boundary, { ...options, align: "end" }).x).toBe(120);
	expect(computePlacement(anchor, size, boundary, { ...options, align: "start", alignOffset: 8 }).x).toBe(188);
});

test("flips to the other side when there is no room", () => {
	const high = { ...anchor, y: 10 };
	expect(computePlacement(high, size, boundary, options)).toMatchObject({ side: "bottom", y: 39 });
	expect(computePlacement(high, size, boundary, { ...options, avoidCollisions: false }).side).toBe("top");
});

test("shifts inside the boundary and keeps the arrow on the anchor", () => {
	const left = { ...anchor, x: 0 };
	expect(computePlacement(left, size, boundary, options)).toMatchObject({ x: 0, arrowOffset: 15 });
	expect(computePlacement(left, size, boundary, { ...options, collisionPadding: { left: 8 } }).x).toBe(8);
	expect(computePlacement(left, size, boundary, { ...options, arrowPadding: 20 }).arrowOffset).toBe(20);
});

test("follows an anchor that leaves, unless told to stay", () => {
	const gone = { ...anchor, x: 600 };
	expect(computePlacement(gone, size, boundary, options)).toMatchObject({ x: 500, detached: true });
	expect(computePlacement(gone, size, boundary, { ...options, sticky: "always" }).x).toBe(300);
});

test("dismisses by behavior", () => {
	expect(shouldDismiss("close", true)).toBe(true);
	expect(shouldDismiss("ignore", false)).toBe(false);
	expect(shouldDismiss("defer-otherwise-close", false)).toBe(true);
	expect(shouldDismiss("defer-otherwise-close", true)).toBe(false);
	expect(shouldDismiss("defer-otherwise-ignore", false)).toBe(false);
});
