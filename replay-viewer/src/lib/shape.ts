// A small description of a JSON document's shape, checked before any view
// reads it. It names the first field that is missing or of the wrong type.
// Fields a shape does not mention are ignored, so a newer server may add some.

export class ShapeError extends Error {
  constructor(readonly path: string, readonly expected: string) {
    super(`Field "${path}" is missing or not ${expected}.`);
  }
}

export type Shape = (value: unknown, path: string) => void;

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);

const check = (expected: string, accepts: (value: unknown) => boolean): Shape => (value, path) => {
  if (!accepts(value)) throw new ShapeError(path, expected);
};

export const string = check("a string", (value) => typeof value === "string");
export const boolean = check("a boolean", (value) => typeof value === "boolean");
/** Every number of the documents is a count, a size or a time: finite and not negative. */
export const number = check("a number of zero or more", (value) =>
  typeof value === "number" && Number.isFinite(value) && value >= 0);

export const oneOf = (...values: string[]): Shape =>
  check(`one of ${values.join(", ")}`, (value) => typeof value === "string" && values.includes(value));

/** A field the server leaves out when it has no value. */
export const optional = (shape: Shape): Shape => (value, path) => {
  if (value !== undefined && value !== null) shape(value, path);
};

export const list = (item: Shape): Shape => (value, path) => {
  if (!Array.isArray(value)) throw new ShapeError(path, "a list");
  value.forEach((element, index) => item(element, `${path}[${index}]`));
};

export const object = (fields: Record<string, Shape>): Shape => (value, path) => {
  if (!isObject(value)) throw new ShapeError(path || "document", "an object");
  for (const [name, shape] of Object.entries(fields)) shape(value[name], path ? `${path}.${name}` : name);
};

/** An object with any field names, all of the same shape. */
export const record = (item: Shape): Shape => (value, path) => {
  if (!isObject(value)) throw new ShapeError(path, "an object");
  for (const [name, element] of Object.entries(value)) item(element, `${path}.${name}`);
};

export const either = (expected: string, ...shapes: Shape[]): Shape => (value, path) => {
  const fits = shapes.some((shape) => {
    try {
      shape(value, path);
      return true;
    } catch {
      return false;
    }
  });
  if (!fits) throw new ShapeError(path, expected);
};
