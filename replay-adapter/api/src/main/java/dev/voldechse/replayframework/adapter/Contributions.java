package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.contribution.FrameworkValue;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;

/** What a watch needs to record what plugins contribute. */
public final class Contributions {

    /** Nothing contributed. */
    public static final State NONE = new State(List.of(), Set.of());

    private Contributions() {
    }

    /**
     * One contribution of one recording.
     *
     * @param source the source its frames carry
     * @param world the world of its track; empty for the global track
     * @param position for a scene contribution, where it is: it is recorded
     *                 while the watch covers that place
     * @param replaces the values of the framework the watch stops recording
     * @param state the packets of the whole content, read on the server thread
     * @param clear the packets that remove it, read on the server thread
     */
    public record Spec(
            int source,
            Optional<Key> world,
            Optional<Supplier<BlockPosition>> position,
            Set<FrameworkValue> replaces,
            Supplier<List<?>> state,
            Supplier<List<?>> clear) {
        public Spec {
            if (source < 1) {
                throw new IllegalArgumentException("source must be positive");
            }
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(position, "position");
            replaces = Set.copyOf(replaces);
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(clear, "clear");
            if (position.isPresent() && world.isEmpty()) {
                throw new IllegalArgumentException("a position needs a world");
            }
        }
    }

    /**
     * Bytes of a plugin's own data in place of a packet.
     *
     * @param state whether they hold the whole state rather than one value
     * @param bytes the bytes
     */
    public record Data(boolean state, byte[] bytes) {
        public Data {
            Objects.requireNonNull(bytes, "bytes");
        }
    }

    /** One contribution on one watch. Both methods may be called from any thread. */
    public interface Handle {

        /** Records a change. */
        void send(Object packet);

        /** Removes the content from the recording and forgets the contribution. */
        void close();
    }

    /**
     * One contributed packet of a checkpoint.
     *
     * @param world the world of its track; empty for the global track
     * @param source the contribution
     * @param packet the native packet
     */
    public record Packet(Optional<String> world, int source, Object packet) {
        public Packet {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(packet, "packet");
        }
    }

    /**
     * What contributions add to a checkpoint.
     *
     * @param packets the whole content of every contribution in the recording
     * @param replaced the values of the framework the checkpoint leaves out
     */
    public record State(List<Packet> packets, Set<FrameworkValue> replaced) {
        public State {
            packets = List.copyOf(packets);
            replaced = Set.copyOf(replaced);
        }
    }
}
