package dev.voldechse.replayframework.adapter.paper.nms.release;

import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.NmsClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.nms.version.MinecraftAccess;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.provider.TestedRelease;
import java.util.List;

/** Minecraft 26.2. */
public final class NmsAdapterVersion implements AdapterVersion {

    private static final List<TestedRelease> TESTED = List.of(new TestedRelease("26.2", 776));

    private final MinecraftAccess minecraft = new NmsMinecraftAccess();

    @Override
    public String adapterId() {
        return "paper-26.2";
    }

    @Override
    public int payloadVersion() {
        return 1;
    }

    @Override
    public List<TestedRelease> testedReleases() {
        return TESTED;
    }

    @Override
    public ClientboundPacketDefinitionCatalog<NmsReplayPacketRewriter> packets() {
        return NmsClientboundPacketCatalog.catalog();
    }

    @Override
    public MinecraftAccess minecraft() {
        return minecraft;
    }
}
