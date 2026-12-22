package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.mobeffect;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.3 about potion effects. */
public final class MobEffectPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            new RemoveMobEffectPacketDefinition(),
            new UpdateMobEffectPacketDefinition());

    private MobEffectPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
