package dev.voldechse.replayframework.adapter.paper.nms.version;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.provider.TestedRelease;
import java.util.List;

/** What a version module brings: the name of its adapter, its packets and its access to Minecraft. */
public interface AdapterVersion {

    /** Stored in every replay of this adapter. It is the same for all hotfixes of the version. */
    String adapterId();

    /** Raised when a change would make older replays of the adapter play wrongly. */
    int payloadVersion();

    /**
     * The releases the adapter was tested with, the one it is built for first.
     *
     * <p>Recordings of their protocols are interchangeable, so a hotfix with a protocol of its own
     * is only entered after the check described in {@code CONTRIBUTING.md}.</p>
     */
    List<TestedRelease> testedReleases();

    /** Every PLAY clientbound packet of the version and what the framework does with it. */
    ClientboundPacketDefinitionCatalog<NmsReplayPacketRewriter> packets();

    MinecraftAccess minecraft();
}
