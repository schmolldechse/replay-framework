package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect;

import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.animation.AnimationPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.mobeffect.MobEffectPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.sound.SoundPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/** The effect packets of Minecraft 26.3 and what the framework does with each of them. */
public final class EffectPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = Stream.of(
                    AnimationPacketDefinitions.definitions(),
                    MobEffectPacketDefinitions.definitions(),
                    SoundPacketDefinitions.definitions(),
                    List.<ClientboundPacketDefinition<NmsReplayPacketRewriter>>of(
                            new BlockDestructionPacketDefinition(),
                            new BossEventPacketDefinition(),
                            new ExplodePacketDefinition(),
                            new LevelParticlesPacketDefinition()))
            .flatMap(Collection::stream)
            .toList();

    private EffectPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
