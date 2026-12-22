package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.block;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.discarded;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.3 about blocks and block entities. */
public final class BlockPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            discarded("block_changed_ack"),
            new BlockEntityDataPacketDefinition(),
            new BlockEventPacketDefinition(),
            new BlockUpdatePacketDefinition(),
            new AddTransientBlockPacketDefinition(),
            new SectionBlocksUpdatePacketDefinition());

    private BlockPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
