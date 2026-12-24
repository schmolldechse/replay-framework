package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;

/**
 * Contract for {@code minecraft:reset_score}.
 *
 * <p>Argus reads the scoreboard of the scene and the packet is replayed with
 * the names of the playback session. See {@code ScoreboardRewrites}.</p>
 */
final class ResetScorePacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:reset_score";

    ResetScorePacketDefinition() {
        super(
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
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, NmsReplayPacketRewriter context) {
        ClientboundResetScorePacket packet = ClientboundResetScorePacket.class.cast(decodedPacket);
        return PacketRewriteResult.send(new ClientboundResetScorePacket(
                context.mapScoreboardEntry(packet.owner()),
                packet.objectiveName() == null ? null : context.mapScoreboardName(packet.objectiveName())));
    }
}
