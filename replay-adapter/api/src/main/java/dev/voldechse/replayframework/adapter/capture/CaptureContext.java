package dev.voldechse.replayframework.adapter.capture;

import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.key.Key;

/**
 * What a packet definition knows about one captured packet.
 *
 * <p>The values are deliberately optional. An adapter must not invent a
 * world or decoded text when the concrete protocol packet does not expose
 * it safely.</p>
 *
 * @param disposition verified packet category
 * @param world the world the packet was sent in, when the adapter can identify it
 * @param normalizedChat normalized chat text, when the packet is chat
 */
public record CaptureContext(
        PacketDisposition disposition,
        Optional<Key> world,
        Optional<String> normalizedChat) {

    /** Validates that nothing is {@code null}. */
    public CaptureContext {
        Objects.requireNonNull(disposition, "disposition");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(normalizedChat, "normalizedChat");
    }
}
