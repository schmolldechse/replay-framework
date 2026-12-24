package dev.voldechse.replayframework.adapter.paper.argus.value;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import java.util.List;

/**
 * One value of a watch that no eye receives, such as the weather of a world, a
 * boss bar or the player list. It is described once: how it is read and which
 * packets give a client that value. The same reading writes the stream and
 * the checkpoint.
 *
 * <p>Used on the server thread only.</p>
 *
 * @param <S> one reading of the value
 */
public interface WatchValue<S> {

    /** The name of the value, unique within a world. Checkpoints order their packets by it. */
    String key();

    /** The checkpoint family of its packets. */
    default PacketCheckpointFamily family() {
        return PacketCheckpointFamily.GLOBAL_STATE;
    }

    /** Reads the current value. */
    S read();

    /** The native packets that set a client to this reading, independently of its previous state. */
    List<Object> packets(S reading);

    /** Whether a client that has {@code sent} needs {@code current}. */
    default boolean changed(S sent, S current) {
        return !sent.equals(current);
    }

    /** The packets that move a client from {@code sent} to {@code current}, empty when it needs none. */
    default List<Object> changes(S sent, S current) {
        return changed(sent, current) ? packets(current) : List.of();
    }

    /** What to compare the next reading with when a reading needed no packet. */
    default S kept(S sent, S current) {
        return sent;
    }

    /** The packets that remove the value from a client whose world leaves the watch. */
    default List<Object> leaving(S sent) {
        return List.of();
    }

    /** The packets of the current value, as a checkpoint stores them. */
    default List<Object> current() {
        return packets(read());
    }
}
