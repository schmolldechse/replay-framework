package dev.voldechse.replayframework.api.contribution;

/**
 * A running data contribution.
 *
 * @param <T> the value
 * @since 1.0
 */
public interface DataContribution<T> extends AutoCloseable {

    /**
     * Records a value. Callable from any thread.
     *
     * @param value the value
     * @since 1.0
     */
    void send(T value);

    @Override
    void close();
}
