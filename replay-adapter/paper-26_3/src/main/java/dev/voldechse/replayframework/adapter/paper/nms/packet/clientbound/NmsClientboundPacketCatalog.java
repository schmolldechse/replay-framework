package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound;

import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.chat.ChatPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.connection.ConnectionPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.diagnostic.DiagnosticPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.EffectPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.EntityPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.player.PlayerPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.scoreboard.ScoreboardPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.ui.UiPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.WorldPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import java.util.Collection;
import java.util.stream.Stream;

/** The packet tables of the adapter: every PLAY packet of its version, domain by domain. */
public final class NmsClientboundPacketCatalog {

    private static final ClientboundPacketDefinitionCatalog<NmsReplayPacketRewriter> CATALOG =
            new ClientboundPacketDefinitionCatalog<>(Stream.of(
                            ChatPacketDefinitions.definitions(),
                            ConnectionPacketDefinitions.definitions(),
                            DiagnosticPacketDefinitions.definitions(),
                            EffectPacketDefinitions.definitions(),
                            EntityPacketDefinitions.definitions(),
                            PlayerPacketDefinitions.definitions(),
                            ScoreboardPacketDefinitions.definitions(),
                            UiPacketDefinitions.definitions(),
                            WorldPacketDefinitions.definitions())
                    .flatMap(Collection::stream)
                    .toList());

    private NmsClientboundPacketCatalog() {
    }

    public static ClientboundPacketDefinitionCatalog<NmsReplayPacketRewriter> catalog() {
        return CATALOG;
    }
}
