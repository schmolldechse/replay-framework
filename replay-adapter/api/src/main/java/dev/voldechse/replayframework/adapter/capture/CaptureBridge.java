package dev.voldechse.replayframework.adapter.capture;

/**
 * Adapter boundary for observing raw clientbound packets without exposing
 * connection or Netty types to the core.
 */
public interface CaptureBridge {

    /**
     * Installs the capture callback exactly once for the active connection path.
     *
     * @param sink callback receiving copied packet data
     * @param failureHandler callback for the first fatal sink failure
     * @throws IllegalStateException when a different callback is already installed
     */
    void install(PacketSink sink, FailureHandler failureHandler);

    /** Removes the capture hook; repeated calls are safe. */
    void uninstall();

    /**
     * Returns whether this bridge currently owns an installed capture hook.
     *
     * @return {@code true} while installed
     */
    boolean installed();

    /** Receives what the adapter captures. */
    interface PacketSink {
        /**
         * Accepts an event without blocking the invoking thread.
         *
         * @param event immutable event
         */
        void accept(CaptureEvent event);

        /**
         * Reports whether at least one recording currently consumes capture
         * data. Adapters use this only to avoid producing synthetic state while
         * the global route has no active recording sessions.
         */
        default boolean hasActiveSinks() {
            return true;
        }

        /**
         * Reports that a packet could not be captured. Every recording that
         * is running now lacks it and fails; later recordings are not
         * affected. This is not an adapter failure: see {@link FailureHandler}
         * for failures that end the bridge.
         *
         * @param cause why the packet could not be captured
         */
        void abortActive(Throwable cause);
    }

    /** Receives the first fatal failure raised while delivering to a sink. */
    @FunctionalInterface
    interface FailureHandler {
        /**
         * Reports a failure without throwing it back into the connection thread.
         *
         * @param cause failure cause
         */
        void onFailure(Throwable cause);
    }
}
