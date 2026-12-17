package dev.voldechse.replayframework.api.contribution;

/**
 * A running packet contribution. Closing it removes its content from the
 * recordings; closing twice does nothing.
 *
 * @since 1.0
 */
public interface PacketContribution extends AutoCloseable {

    /**
     * Records a change of the content. Callable from any thread; the packets of
     * one contribution keep their order. A change made while the content is in
     * no recording is not recorded, because its {@link PacketValue#state()}
     * holds it.
     *
     * @param packet a packet object of the running server
     * @throws IllegalArgumentException when the packet may not be contributed
     * @since 1.0
     */
    void send(Object packet);

    @Override
    void close();
}
