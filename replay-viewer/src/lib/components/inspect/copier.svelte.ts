// Copying a value of a packet. All values share one tooltip, which also says
// that the value under it was copied.
import { createTether } from "#lib/components/ui/tooltip/index.ts";

export class Copier {
	readonly tether = createTether();
	/** The value copied last, as long as the answer is shown. */
	answer = $state.raw<{ id: string; copied: boolean }>();
	#timer?: ReturnType<typeof setTimeout>;

	async copy(id: string, text: string): Promise<void> {
		let copied = true;
		try {
			await navigator.clipboard.writeText(text);
		} catch {
			copied = false;
		}
		clearTimeout(this.#timer);
		this.answer = { id, copied };
		this.#timer = setTimeout(() => (this.answer = undefined), 2000);
	}
}
