package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;

/**
 * Contract for {@code minecraft:reset_score}.
 *
 * <p>Argus reads the scoreboard of the scene and the packet is replayed with
 * the names of the playback session; see {@code ScoreboardRewrites}.</p>
 */
final class Id080ResetScorePacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x50;
    static final String IDENTIFIER = "minecraft:reset_score";

    Id080ResetScorePacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly());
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
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, Paper26_3ReplayPacketRewriter context) {
        ClientboundResetScorePacket packet = ClientboundResetScorePacket.class.cast(decodedPacket);
        return PacketRewriteResult.send(new ClientboundResetScorePacket(
                context.mapScoreboardEntry(packet.owner()),
                packet.objectiveName() == null ? null : context.mapScoreboardName(packet.objectiveName())));
    }
}
