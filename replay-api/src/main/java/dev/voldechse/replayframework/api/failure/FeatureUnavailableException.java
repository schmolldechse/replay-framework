package dev.voldechse.replayframework.api.failure;

/**
 * The operation is not available on this server now: the feature is not
 * configured, its limit of concurrent use is reached, or the framework is
 * shutting down.
 *
 * @since 1.0
 */
public final class FeatureUnavailableException extends ReplayException {
    /**
     * Creates the failure of a feature that cannot be used now.
     *
     * @param message why the feature is unavailable
     */
    public FeatureUnavailableException(String message) {
        super(message, null);
    }
}
