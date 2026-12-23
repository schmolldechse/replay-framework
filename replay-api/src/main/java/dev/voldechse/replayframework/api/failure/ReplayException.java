package dev.voldechse.replayframework.api.failure;

import org.jspecify.annotations.Nullable;

/**
 * Base of every failure the framework reports to an integration. The subclass
 * says what happened; catch the subclass you can react to.
 *
 * <p>A stage fails with one of these exceptions. A stage derived from it, for
 * example by {@code thenApply}, fails with a {@link
 * java.util.concurrent.CompletionException} whose cause is the exception.
 * Wrong arguments are programming errors and stay {@link
 * IllegalArgumentException} or {@link NullPointerException}.</p>
 *
 * @since 1.0
 */
public abstract class ReplayException extends RuntimeException {
    /**
     * Creates a failure an integration may have to handle.
     *
     * @param message what happened, without payloads, credentials or paths
     * @param cause the underlying failure, or {@code null}
     */
    protected ReplayException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
