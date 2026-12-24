package dev.voldechse.replayframework.api.failure;

/**
 * The artifact storage or the replay catalog database failed. {@link #code()}
 * is {@link ReplayFailureCode#STORAGE_ERROR} or {@link
 * ReplayFailureCode#DATABASE_ERROR}. Trying again later can succeed.
 *
 * @since 1.0
 */
public final class ReplayStorageException extends ReplayFailureException {
    private ReplayStorageException(ReplayFailureCode code, String message, Throwable cause) {
        super(code, message, cause);
    }

    /**
     * {@return a failure of the artifact storage}
     *
     * @param message what could not be read, written or deleted
     * @param cause the failure of the storage
     */
    public static ReplayStorageException storage(String message, Throwable cause) {
        return new ReplayStorageException(ReplayFailureCode.STORAGE_ERROR, message, cause);
    }

    /**
     * {@return a failure of the replay catalog database}
     *
     * @param message what the database could not do
     * @param cause the failure of the database
     */
    public static ReplayStorageException database(String message, Throwable cause) {
        return new ReplayStorageException(ReplayFailureCode.DATABASE_ERROR, message, cause);
    }
}
