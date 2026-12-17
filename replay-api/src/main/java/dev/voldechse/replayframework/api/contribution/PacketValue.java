package dev.voldechse.replayframework.api.contribution;

import java.util.List;

/**
 * The content of a packet contribution. Both methods are called on the server
 * thread and return packet objects of the running server.
 *
 * @since 1.0
 */
public interface PacketValue {

    /**
     * The packets that give a client the whole content as it is now. They are
     * written when the contribution enters a recording and into every
     * checkpoint, so they must be able to stand on their own.
     *
     * @return the packets
     * @since 1.0
     */
    List<?> state();

    /**
     * The packets that remove the content again.
     *
     * @return the packets
     * @since 1.0
     */
    List<?> clear();
}
