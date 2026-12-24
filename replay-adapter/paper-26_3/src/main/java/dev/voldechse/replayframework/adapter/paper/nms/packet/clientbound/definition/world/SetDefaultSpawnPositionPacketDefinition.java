package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.world.level.storage.LevelData;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:set_default_spawn_position}.
 *
 * <p>Paper carries dimension-scoped spawn position and orientation in
 * {@link LevelData.RespawnData}. Preserve all four parts as checkpointed scene
 * state.</p>
 */
final class SetDefaultSpawnPositionPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetDefaultSpawnPositionPacket,
        SetDefaultSpawnPositionPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_default_spawn_position";

    SetDefaultSpawnPositionPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                ClientboundSetDefaultSpawnPositionPacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.DIMENSION_SPAWN);
    }

    @Override
    protected Value read(ClientboundSetDefaultSpawnPositionPacket packet) {
        return new Value(packet.respawnData());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundSetDefaultSpawnPositionPacket rebuild(Value value) {
        return new ClientboundSetDefaultSpawnPositionPacket(value.respawnData());
    }

    record Value(LevelData.RespawnData respawnData) {

        Value {
            Objects.requireNonNull(respawnData, "respawnData");
        }
    }

    /** The spawn is sampled by the scene. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
