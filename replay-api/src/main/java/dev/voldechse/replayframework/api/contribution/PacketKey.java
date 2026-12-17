package dev.voldechse.replayframework.api.contribution;

import java.util.Objects;
import net.kyori.adventure.key.Key;

/**
 * A plugin's name for one kind of packet contribution.
 *
 * @param key the namespaced key
 * @since 1.0
 */
public record PacketKey(Key key) {

    /** Requires the key. */
    public PacketKey {
        Objects.requireNonNull(key, "key");
    }

    /**
     * @param key the namespaced key
     * @return the packet key
     * @since 1.0
     */
    public static PacketKey of(Key key) {
        return new PacketKey(key);
    }
}
