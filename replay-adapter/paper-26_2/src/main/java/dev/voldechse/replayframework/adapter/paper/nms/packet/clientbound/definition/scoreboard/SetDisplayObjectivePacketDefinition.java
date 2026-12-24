package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.ScoreboardRewrites;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;

/**
 * Contract for {@code minecraft:set_display_objective}.
 *
 * <p>The packet selects or clears one of the client's scoreboard display
 * slots: the player list, sidebar, below-name display, or a team-colored
 * sidebar. Argus reads the slots of the recorded scoreboard. Playback gives
 * the objective the session's name. The empty objective name is the
 * protocol's clear-slot value.</p>
 */
final class SetDisplayObjectivePacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:set_display_objective";

    SetDisplayObjectivePacketDefinition() {
        super(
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
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, NmsReplayPacketRewriter context) {
        return PacketRewriteResult.send(ScoreboardRewrites.display(
                ClientboundSetDisplayObjectivePacket.class.cast(decodedPacket), context));
    }
}
