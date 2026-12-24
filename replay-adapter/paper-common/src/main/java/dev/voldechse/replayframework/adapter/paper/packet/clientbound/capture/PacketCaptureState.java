package dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture;

import dev.voldechse.replayframework.adapter.capture.CaptureContext;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import java.util.Optional;
import java.util.UUID;

/** Mutable, adapter-owned state available while packet definitions interpret capture observations. */
public interface PacketCaptureState {

    Optional<String> world(UUID connectionId);

    void world(UUID connectionId, String world);

    /** Creates a packet context using this adapter's version-specific world representation. */
    CaptureContext contextForConnection(UUID connectionId, PacketDisposition disposition);

    void removeConnection(UUID connectionId);
}
