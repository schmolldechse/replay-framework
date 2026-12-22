package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.diagnostic;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.discarded;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The diagnostic packets of Minecraft 26.2 and what the framework does with each of them. */
public final class DiagnosticPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS =
            List.of(
                    discarded("debug/block_value"),
                    discarded("debug/chunk_value"),
                    discarded("debug/entity_value"),
                    discarded("debug/event"),
                    discarded("debug_sample"),
                    discarded("game_test_highlight_pos"),
                    discarded("tag_query"),
                    discarded("test_instance_block_status"));

    private DiagnosticPacketDefinitions() {}

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
