package dev.voldechse.replayframework.api.failure;

/**
 * Stable classification of why a recording or a playback failed. It is
 * reported by failure events, by {@link
 * dev.voldechse.replayframework.api.recording.RecordingSession#failureCode()}
 * and by every {@link ReplayFailureException}.
 */
public enum ReplayFailureCode {
    /** The server process stopped before the recording could be finalized. */
    SERVER_CRASH,
    /** The bounded capture or persistence queue could not accept a packet. */
    QUEUE_OVERFLOW,
    /** The adapter rejected or could not process a packet or state. */
    ADAPTER_ERROR,
    /** The configured artifact storage failed. */
    STORAGE_ERROR,
    /** The replay catalog database operation failed. */
    DATABASE_ERROR,
    /** A replay artifact failed an integrity or decoding check. */
    CORRUPT_DATA,
    /** The active adapter does not match the replay adapter contract. */
    INCOMPATIBLE_ADAPTER,
    /** The replay uses a format version or required feature this framework cannot read. */
    UNSUPPORTED_FORMAT,
    /** An otherwise unclassified internal failure occurred. */
    INTERNAL_ERROR
}
