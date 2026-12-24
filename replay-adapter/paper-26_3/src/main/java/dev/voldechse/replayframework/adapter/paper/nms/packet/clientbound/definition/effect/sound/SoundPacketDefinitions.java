package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.sound;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.3 about sounds. */
public final class SoundPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            new SoundEntityPacketDefinition(),
            new SoundPacketDefinition(),
            new StopSoundPacketDefinition());

    private SoundPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
