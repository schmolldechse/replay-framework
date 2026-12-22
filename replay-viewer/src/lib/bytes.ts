// Byte helpers over the browser's own APIs.

export class TooLargeError extends Error {}

export function fromBase64(text: string): Uint8Array<ArrayBuffer> {
	const binary = atob(text.replaceAll("-", "+").replaceAll("_", "/"));
	return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

export function toBase64Url(bytes: Uint8Array): string {
	const text = btoa(String.fromCharCode(...bytes));
	return text.replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

export async function gzip(bytes: Uint8Array<ArrayBuffer>): Promise<Uint8Array<ArrayBuffer>> {
	const stream = new Blob([bytes]).stream().pipeThrough(new CompressionStream("gzip"));
	return new Uint8Array(await new Response(stream).arrayBuffer());
}

/** Decompresses gzipped UTF-8 text, stopping once it exceeds `maxBytes`. */
export async function gunzipText(compressed: BufferSource, maxBytes: number): Promise<string> {
	const reader = new Blob([compressed]).stream().pipeThrough(new DecompressionStream("gzip")).getReader();
	const decoder = new TextDecoder();
	let text = "";
	let total = 0;
	for (;;) {
		const { done, value } = await reader.read();
		if (done) return text + decoder.decode();
		total += value.byteLength;
		if (total > maxBytes) {
			await reader.cancel();
			throw new TooLargeError(`more than ${maxBytes} bytes`);
		}
		text += decoder.decode(value, { stream: true });
	}
}
