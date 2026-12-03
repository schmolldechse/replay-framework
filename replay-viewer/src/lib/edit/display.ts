// How the editor words fields and values.
import { DESCRIPTION, TITLE } from "./form";

/** A field as the person calls it; registered keys are their own name. */
export const fieldName = (field: string) => (field === TITLE ? "Title" : field === DESCRIPTION ? "Description" : field);

/** A choice of a select: strings without their quotes. */
export function display(json: string): string {
  try {
    const value: unknown = JSON.parse(json);
    return typeof value === "string" ? value : json;
  } catch {
    return json;
  }
}

/** The height of a text area that fits what it holds, within bounds. */
export const lines = (text: string, least = 1) => Math.min(12, Math.max(least, text.split("\n").length));
