package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound;

import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/** The packet IDs of the Minecraft version the tests run against; no test names a number of its own. */
public final class PlayPackets {

    private PlayPackets() {
    }

    /**
     * The numeric ID of a PLAY clientbound packet.
     *
     * @param identifier the packet's name, such as {@code minecraft:add_entity}
     */
    public static int id(String identifier) {
        return Live.REGISTRY.find("play.clientbound." + identifier).orElseThrow().packetId();
    }

    /** Test constants are read before {@code @BeforeAll}, so this starts Minecraft's registries itself. */
    private static final class Live {
        private static final PacketRegistry REGISTRY = discover();

        private static PacketRegistry discover() {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            return NmsPacketRegistry.discover(new NmsAdapterVersion());
        }
    }
}
