package dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture;

import dev.voldechse.replayframework.adapter.capture.CaptureContext;
import java.util.Objects;
import java.util.Optional;

/** Small helpers for packet definitions to add only protocol-proven context. */
public final class CaptureContexts {

    private CaptureContexts() {}

    public static CaptureContext withChat(CaptureContext base, String text) {
        Objects.requireNonNull(base, "base");
        return new CaptureContext(
                base.disposition(),
                base.world(),
                Optional.of(Objects.requireNonNull(text, "text")));
    }
}
