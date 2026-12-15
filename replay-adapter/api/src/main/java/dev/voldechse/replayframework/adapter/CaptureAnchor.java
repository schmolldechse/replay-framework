package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.util.Objects;
import net.kyori.adventure.key.Key;

/**
 * The latest known world position of a packet's recipient. Private perspective
 * packets use it when they enter the recipient's state track, which has no
 * packet position of its own.
 *
 * @param world the recipient's world
 * @param position the recipient's block position
 */
public record CaptureAnchor(Key world, BlockPosition position) {

    /** Validates the anchor. */
    public CaptureAnchor {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(position, "position");
    }
}
