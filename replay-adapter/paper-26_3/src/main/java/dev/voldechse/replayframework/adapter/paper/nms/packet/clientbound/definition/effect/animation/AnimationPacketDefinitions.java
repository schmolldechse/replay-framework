package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.animation;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerEvent;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.3 about what entities are seen doing. */
public final class AnimationPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            new AnimatePacketDefinition(),
            new SwingAnimationPacketDefinition(),
            new DamageEventPacketDefinition(),
            new EntityEventPacketDefinition(),
            viewerEvent("hurt_animation"),
            new TakeItemEntityPacketDefinition());

    private AnimationPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
