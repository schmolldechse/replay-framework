package dev.voldechse.replayframework.api.replay.content;

import java.util.Objects;
import net.kyori.adventure.key.Key;

/**
 * Something a replay refers to and this server does not have, such as an
 * enchantment of a data pack that was removed since the recording.
 *
 * <p>A replay is read without it: an item lacks the enchantment, and a biome is
 * shown as plains.</p>
 *
 * @param registry what it is, such as {@code minecraft:enchantment}
 * @param entry its name on the server that recorded the replay
 * @since 1.0
 */
public record MissingEntry(Key registry, Key entry) {

    /** Validates that both names are present. */
    public MissingEntry {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(entry, "entry");
    }

    @Override
    public String toString() {
        return entry.asString() + " (" + registry.asString() + ")";
    }
}
