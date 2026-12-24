package dev.voldechse.replayframework.adapter.provider;

import java.util.Objects;

/**
 * A Minecraft release an adapter was tested with.
 *
 * @param minecraftVersion the release, such as {@code 26.3} or {@code 26.3.1}
 * @param protocolVersion its protocol version, a hotfix may have another one than the release it fixes
 */
public record TestedRelease(String minecraftVersion, int protocolVersion) {

    public TestedRelease {
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        if (minecraftVersion.isBlank()) {
            throw new IllegalArgumentException("minecraftVersion must not be blank");
        }
        if (protocolVersion < 0) {
            throw new IllegalArgumentException("protocolVersion must not be negative");
        }
    }
}
