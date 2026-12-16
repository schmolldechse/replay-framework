package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.capture.BossBarCaptureState;
import java.util.Optional;
import java.util.UUID;

/** Mutable, adapter-owned state available while packet definitions interpret capture observations. */
public interface PacketCaptureState {

    Optional<String> world(UUID connectionId);

    void world(UUID connectionId, String world);

    /** The active boss bars of the capture, folded from the per-recipient packets. */
    BossBarCaptureState bossBars();

    /** Creates a packet context using this adapter's version-specific world representation. */
    CaptureContext contextForConnection(UUID connectionId, PacketDisposition disposition);

    void removeConnection(UUID connectionId);
}
