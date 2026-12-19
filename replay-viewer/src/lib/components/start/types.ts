/** A file that could not be opened. */
export interface OpenFailure {
	file: string;
	/** A full sentence: why it could not be opened. */
	reason: string;
}

/** An encrypted report that waits for its key. */
export interface SealedFile {
	name: string;
	/** Why the last key did not open it. */
	error?: string;
}

export interface KeyFormProps {
	sealed: SealedFile;
	onkey: (key: string) => void;
	oncancel: () => void;
}
