// Opens a .replayreport, the format ReportEnvelope writes on the server:
// "RFR1", version 1, a 12 byte nonce, then AES-256-GCM over the gzipped
// report with magic and version authenticated. Decryption uses the
// browser's Web Crypto API; the key never leaves the page.

const HEADER = [0x52, 0x46, 0x52, 0x31, 1];
const NONCE_BYTES = 12;
const MAX_REPORT_BYTES = 256 * 1024 * 1024;

export class EnvelopeError extends Error {}

export function isEnvelope(bytes: Uint8Array): boolean {
  return bytes.length >= 4 && HEADER.slice(0, 4).every((value, index) => bytes[index] === value);
}

function decodeKey(key: string): Uint8Array<ArrayBuffer> {
  const text = key.trim();
  if (!/^[A-Za-z0-9_-]{43}$/.test(text)) throw new EnvelopeError("That is not a report key: it has 43 characters.");
  const binary = atob(text.replaceAll("-", "+").replaceAll("_", "/"));
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

async function inflate(compressed: ArrayBuffer): Promise<string> {
  const reader = new Blob([compressed]).stream().pipeThrough(new DecompressionStream("gzip")).getReader();
  const decoder = new TextDecoder();
  let text = "";
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) return text + decoder.decode();
    total += value.byteLength;
    if (total > MAX_REPORT_BYTES) {
      await reader.cancel();
      throw new EnvelopeError("The report is larger than 256 MiB.");
    }
    text += decoder.decode(value, { stream: true });
  }
}

/** The report's JSON text. */
export async function openEnvelope(bytes: Uint8Array<ArrayBuffer>, key: string): Promise<string> {
  if (!isEnvelope(bytes) || bytes.length < HEADER.length + NONCE_BYTES) {
    throw new EnvelopeError("This is not a replay report file.");
  }
  if (bytes[4] !== HEADER[4]) {
    throw new EnvelopeError(`This report has version ${bytes[4]}; this viewer reads version 1. Update the viewer.`);
  }
  if (!globalThis.crypto?.subtle) {
    throw new EnvelopeError("The browser can only decrypt on https or localhost. Open the viewer there.");
  }
  const secret = await crypto.subtle.importKey("raw", decodeKey(key), "AES-GCM", false, ["decrypt"]);
  let compressed: ArrayBuffer;
  try {
    compressed = await crypto.subtle.decrypt(
      {
        name: "AES-GCM",
        iv: bytes.subarray(HEADER.length, HEADER.length + NONCE_BYTES),
        additionalData: bytes.subarray(0, HEADER.length),
      },
      secret,
      bytes.subarray(HEADER.length + NONCE_BYTES),
    );
  } catch {
    throw new EnvelopeError("The key does not open this report. Copy the whole link or key again.");
  }
  return inflate(compressed);
}
