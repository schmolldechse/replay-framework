// Checks a document against its schema and names the first field that is
// missing or wrong in the words of the viewer.
import type { SchemaError, Validator } from "./generated/validators";

const WORDS: Record<string, string> = {
  string: "a string",
  number: "a number",
  boolean: "a boolean",
  array: "a list",
  object: "an object",
};

/** /tracks/0/packets/0 and a field name -> tracks[0].packets[0].name */
function path(error: SchemaError): string {
  const parts = error.instancePath.split("/").slice(1);
  if (typeof error.params.missingProperty === "string") parts.push(error.params.missingProperty);
  return parts.reduce((all, part) => (/^\d+$/.test(part) ? `${all}[${part}]` : all ? `${all}.${part}` : part), "");
}

function expected(error: SchemaError): string {
  if (error.keyword === "type") return WORDS[String(error.params.type)] ?? String(error.params.type);
  if (error.keyword === "enum") return `one of ${(error.params.allowedValues as string[]).join(", ")}`;
  if (error.keyword === "minimum") return "a number of zero or more";
  return "there";
}

/** The reason a document does not fit, or nothing when it does. */
export function problem(validator: Validator, document: unknown): string | undefined {
  if (validator(document)) return undefined;
  const error = validator.errors?.[0];
  if (!error) return "The file does not fit its schema.";
  return error.keyword === "required"
    ? `Field "${path(error)}" is missing.`
    : `Field "${path(error)}" is not ${expected(error)}.`;
}
