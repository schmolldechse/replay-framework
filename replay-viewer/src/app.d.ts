// See https://svelte.dev/docs/kit/types#app.d.ts
declare global {
	namespace App {
		interface Error {
			/** The id an unexpected error was logged with on the server. */
			incident?: string;
		}
	}
}

export {};
