package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2ReplayPacketRewriter;

/**
 * Viewer-local contract for {@code minecraft:set_player_team}.
 *
 * <p>The packet creates, changes or removes teams in the receiving client's
 * scoreboard and applies team presentation to its members. Those teams belong
 * to the recorded connection, so the packet is discarded before
 * decoding or forwarding it to preserve the observer's scoreboard.</p>
 */
final class Id109SetPlayerTeamPacketDefinition
        extends ClientboundPacketDefinition<Paper26_2ReplayPacketRewriter> {

    static final int PACKET_ID = 0x6D;
    static final String IDENTIFIER = "minecraft:set_player_team";

    Id109SetPlayerTeamPacketDefinition() {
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
    public boolean worldWide() {
        return true;
    }

    /** Argus reads the scoreboard of the scene itself. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }

    @Override
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, Paper26_2ReplayPacketRewriter context) {
        return PacketRewriteResult.send(ScoreboardRewrites.team(
                ClientboundSetPlayerTeamPacket.class.cast(decodedPacket), context));
    }
}
