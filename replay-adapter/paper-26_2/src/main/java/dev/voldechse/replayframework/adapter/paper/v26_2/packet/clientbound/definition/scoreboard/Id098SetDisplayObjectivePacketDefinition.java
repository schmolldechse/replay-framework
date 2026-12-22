package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2ReplayPacketRewriter;

/**
 * Contract for {@code minecraft:set_display_objective}.
 *
 * <p>The packet selects or clears one of the client's scoreboard display
 * slots: the player list, sidebar, below-name display, or a team-colored
 * sidebar. Argus reads the slots of the recorded scoreboard; playback gives
 * the objective the session's name. The empty objective name is the
 * protocol's clear-slot value.</p>
 */
final class Id098SetDisplayObjectivePacketDefinition
        extends ClientboundPacketDefinition<Paper26_2ReplayPacketRewriter> {

    static final int PACKET_ID = 0x62;
    static final String IDENTIFIER = "minecraft:set_display_objective";

    Id098SetDisplayObjectivePacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES));
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.SCOREBOARD);
    }

    /** A scoreboard is not a place. */
    @Override
    public SceneTrack sceneTrack() {
        return SceneTrack.GLOBAL;
    }

    /** Argus reads the scoreboard of the scene itself. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }

    @Override
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, Paper26_2ReplayPacketRewriter context) {
        return PacketRewriteResult.send(ScoreboardRewrites.display(
                ClientboundSetDisplayObjectivePacket.class.cast(decodedPacket), context));
    }
}
