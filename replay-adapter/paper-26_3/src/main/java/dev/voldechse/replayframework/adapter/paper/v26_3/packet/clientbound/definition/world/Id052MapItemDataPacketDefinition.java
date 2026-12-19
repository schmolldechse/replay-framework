package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.world;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.playback.ReplayIdentityMap;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.world.level.saveddata.maps.MapId;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;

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
final class Id052MapItemDataPacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x34;
    static final String IDENTIFIER = "minecraft:map_item_data";

    Id052MapItemDataPacketDefinition() {
        super(
                PACKET_ID,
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
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, Paper26_3ReplayPacketRewriter context) {
        ClientboundMapItemDataPacket packet = ClientboundMapItemDataPacket.class.cast(decodedPacket);
        return PacketRewriteResult.send(new ClientboundMapItemDataPacket(
                new MapId(ReplayIdentityMap.replayMapId(packet.mapId().id())),
                packet.scale(),
                packet.locked(),
                packet.decorations(),
                packet.colorPatch()));
    }
}
