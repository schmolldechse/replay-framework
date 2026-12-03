// Searching the field tree of a packet, and its bytes as text.
import type { PacketField } from "../generated/inspector";

/**
 * The part of a tree that matches: a matching field keeps everything below
 * it, others only the way to a match.
 */
export function search(field: PacketField, query: string): PacketField | undefined {
  const wanted = query.trim().toLowerCase();
  if (!wanted) return field;
  const matches = [field.name, field.value ?? "", field.type].some((text) => text.toLowerCase().includes(wanted));
  if (matches) return field;
  const children = field.children.flatMap((child) => search(child, wanted) ?? []);
  return children.length ? { ...field, children } : undefined;
}

const WIDTH = 16;

/** Offset, hex and printable characters, sixteen bytes a line. */
export function hexDump(bytes: Uint8Array, lines = Infinity): string {
  const total = Math.min(lines, Math.ceil(bytes.length / WIDTH));
  const text: string[] = [];
  for (let line = 0; line < total; line++) {
    const part = bytes.subarray(line * WIDTH, (line + 1) * WIDTH);
    const hex = Array.from(part, (byte) => byte.toString(16).padStart(2, "0"));
    const ascii = Array.from(part, (byte) => (byte >= 32 && byte < 127 ? String.fromCharCode(byte) : "."));
    const offset = (line * WIDTH).toString(16).padStart(6, "0");
    text.push(`${offset}  ${hex.slice(0, 8).join(" ").padEnd(23)}  ${hex.slice(8).join(" ").padEnd(23)}  ${ascii.join("")}`);
  }
  return text.join("\n");
}
