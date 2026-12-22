package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.playback.ReplayIdentityMap;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.world.level.saveddata.maps.MapId;

/**
 * Viewer-local saved map data update for {@code minecraft:map_item_data}.
 *
 * <p>The packet updates client-side map pixels and decorations under a numeric
 * map ID. Map items and item-frame contents refer to that same ID. Replaying
 * this packet with the source ID could overwrite an observer map, while
 * changing only this packet's ID would disconnect the update from its item
 * references. Player copies are therefore discarded before capture; map
 * contents are a separate sampling concern.</p>
 */
final class MapItemDataPacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:map_item_data";

    MapItemDataPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES));
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.MAPS);
    }

    /** Argus reads the maps of the scene itself. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }

    @Override
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, NmsReplayPacketRewriter context) {
        ClientboundMapItemDataPacket packet = ClientboundMapItemDataPacket.class.cast(decodedPacket);
        return PacketRewriteResult.send(new ClientboundMapItemDataPacket(
                new MapId(ReplayIdentityMap.replayMapId(packet.mapId().id())),
                packet.scale(),
                packet.locked(),
                packet.decorations(),
                packet.colorPatch()));
    }
}
