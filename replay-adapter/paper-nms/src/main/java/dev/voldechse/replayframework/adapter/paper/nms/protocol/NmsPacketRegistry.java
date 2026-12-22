package dev.voldechse.replayframework.adapter.paper.nms.protocol;

import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.protocol.PaperPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.protocol.ProtocolSnapshot;
import java.util.Objects;

/** Builds the packet registry from the server's live registries and the packet tables of a version. */
public final class NmsPacketRegistry {

    private NmsPacketRegistry() {
    }

    /** Discovers and classifies every packet the running server sends. */
    public static PaperPacketRegistry discover(AdapterVersion version) {
        return fromSnapshot(version, new NmsProtocolIntrospector(version.adapterId()).inspect());
    }

    /** Creates a registry from a snapshot; used by the adapter and its tests. */
    public static PaperPacketRegistry fromSnapshot(AdapterVersion version, ProtocolSnapshot snapshot) {
        return PaperPacketRegistry.fromSnapshot(
                Objects.requireNonNull(snapshot, "snapshot"),
                codecPrefix(version.adapterId()),
                version.packets());
    }

    /** What the codec keys of an adapter begin with. */
    static String codecPrefix(String adapterId) {
        return adapterId + "/";
    }
}
