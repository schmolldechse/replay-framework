package dev.voldechse.replayframework.adapter.paper.argus.state;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.util.Objects;

/**
 * What the server told the recording it changed: a block that may hold
 * state, or something that holds the state of a subject, such as an entity or
 * its inventory.
 */
public sealed interface StateChange {

    /**
     * A block of a world changed, or may have changed.
     *
     * @param world namespaced world key
     * @param position the block
     */
    record Block(String world, BlockPosition position) implements StateChange {
        public Block {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(position, "position");
        }
    }

    /**
     * The state of whatever this object belongs to changed. What it belongs
     * to is up to the aspects of the subject.
     *
     * @param owner the server's object: an entity or an inventory
     */
    record Owner(Object owner) implements StateChange {
        public Owner {
            Objects.requireNonNull(owner, "owner");
        }
    }
}
