package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import java.util.List;

/**
 * One value of a world that no eye receives, such as the weather. It is
 * described once: how it is read and which packets give a client that value.
 *
 * <p>Used on the server thread only.</p>
 *
 * @param <S> one reading of the value
 */
public interface AmbientValue<S> {

    /** The name of the value, unique within a world; checkpoints order their packets by it. */
    String key();

    /** The checkpoint family of its packets. */
    default PacketCheckpointFamily family() {
        return PacketCheckpointFamily.GLOBAL_STATE;
    }

    /** Reads the current value. */
    S read();

    /** The native packets that set a client to this reading, whatever it had before. */
    List<Object> packets(S reading);

    /** Whether a client that has {@code sent} needs {@code current}. */
    default boolean changed(S sent, S current) {
        return !sent.equals(current);
    }

    /** The packets of the current value, as a checkpoint stores them. */
    default List<Object> current() {
        return packets(read());
    }
}
