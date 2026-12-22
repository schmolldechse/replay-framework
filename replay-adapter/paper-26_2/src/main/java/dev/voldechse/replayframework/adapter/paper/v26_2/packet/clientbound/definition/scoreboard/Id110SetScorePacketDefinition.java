package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2ReplayPacketRewriter;

/**
 * Contract for {@code minecraft:set_score}.
 *
 * <p>Argus reads the scoreboard of the scene and the packet is replayed with
 * the names of the playback session; see {@code ScoreboardRewrites}.</p>
 */
final class Id110SetScorePacketDefinition
        extends ClientboundPacketDefinition<Paper26_2ReplayPacketRewriter> {

    static final int PACKET_ID = 0x6E;
    static final String IDENTIFIER = "minecraft:set_score";

    Id110SetScorePacketDefinition() {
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
        ClientboundSetScorePacket packet = ClientboundSetScorePacket.class.cast(decodedPacket);
        return PacketRewriteResult.send(new ClientboundSetScorePacket(
                context.mapScoreboardEntry(packet.owner()),
                context.mapScoreboardName(packet.objectiveName()),
                packet.score(),
                packet.display(),
                packet.numberFormat()));
    }
}
