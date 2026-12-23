package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.argus.state.StateChange;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** What an event of the {@linkplain dev.voldechse.replayframework.hook.ServerHook server hook} means to a recording. */
public sealed interface ServerReport {

    /**
     * A packet the server sends from a place.
     *
     * @param world the dimension key
     * @param x the x coordinate of the place
     * @param y the y coordinate of the place
     * @param z the z coordinate of the place
     * @param packet the native packet
     * @param everywhere whether it reaches the players of every world
     */
    record Sent(String world, double x, double y, double z, Object packet, boolean everywhere)
            implements ServerReport {

        /** Validates the world and the packet. */
        public Sent {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(packet, "packet");
        }
    }

    /**
     * State changed that Argus reads by itself in the next tick.
     *
     * @param change what changed
     */
    record Changed(StateChange change) implements ServerReport {

        /** Validates the change. */
        public Changed {
            Objects.requireNonNull(change, "change");
        }
    }

    /**
     * Something about an entity changed that no client in range is told, as the
     * packets that say so.
     *
     * @param world the dimension key
     * @param entityId its protocol entity ID
     * @param player the entity when it is a player, whose own state it is too
     * @param packets the native packets
     */
    record EntityChanged(String world, int entityId, Optional<CaptureSubject> player, List<Object> packets)
            implements ServerReport {

        /** Copies the packets. */
        public EntityChanged {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(player, "player");
            packets = List.copyOf(packets);
        }
    }
}
