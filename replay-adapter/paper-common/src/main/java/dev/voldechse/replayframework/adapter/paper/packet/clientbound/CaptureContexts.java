package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.CaptureContext;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.key.Key;

/** Small helpers for packet definitions to add only protocol-proven context. */
public final class CaptureContexts {

    private CaptureContexts() {}

    public static CaptureContext inWorld(CaptureContext base, Key world) {
        Objects.requireNonNull(base, "base");
        return new CaptureContext(
                base.disposition(),
                Optional.of(Objects.requireNonNull(world, "world")),
                base.normalizedChat(),
                base.customPayloadChannel());
    }

    public static CaptureContext withChat(CaptureContext base, String text) {
        Objects.requireNonNull(base, "base");
        return new CaptureContext(
                base.disposition(),
                base.world(),
                Optional.of(Objects.requireNonNull(text, "text")),
                base.customPayloadChannel());
    }

    public static CaptureContext withCustomPayloadChannel(CaptureContext base, Key channel) {
        Objects.requireNonNull(base, "base");
        return new CaptureContext(
                base.disposition(),
                base.world(),
                base.normalizedChat(),
                Optional.of(Objects.requireNonNull(channel, "channel")));
    }
}
