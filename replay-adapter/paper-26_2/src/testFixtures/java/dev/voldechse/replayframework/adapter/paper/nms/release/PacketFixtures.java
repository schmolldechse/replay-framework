package dev.voldechse.replayframework.adapter.paper.nms.release;

import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.ExpectedPacket;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.network.chat.SignedMessageBody;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;

/** Packets the shared tests need and that Minecraft 26.2 builds in its own way. */
public final class PacketFixtures {

    /** The packets this version has beyond those every supported version has. */
    public static final List<ExpectedPacket> ADDED_PACKETS = List.of();

    private PacketFixtures() {
    }

    /** A relative movement. The deltas are in 1/4096 block. */
    public static ClientboundMoveEntityPacket.Pos move(int entityId, int dx, int dy, int dz) {
        return new ClientboundMoveEntityPacket.Pos(
                entityId, (short) dx, (short) dy, (short) dz, true);
    }

    public static ClientboundEntityPositionSyncPacket positionSync(
            int entityId, Vec3 position, float yRot, float xRot, boolean onGround) {
        return new ClientboundEntityPositionSyncPacket(
                entityId, new PositionMoveRotation(position, Vec3.ZERO, yRot, xRot), onGround);
    }

    /** The packet that shows an entity swinging its main hand. */
    public static Packet<?> armSwing(int entityId) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(entityId);
            buffer.writeByte(ClientboundAnimatePacket.SWING_MAIN_HAND);
            return ClientboundAnimatePacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    /** An unsigned chat message everybody sees in full. */
    public static ClientboundPlayerChatPacket playerChat(
            int globalIndex, UUID sender, int index, SignedMessageBody.Packed body, ChatType.Bound type) {
        return new ClientboundPlayerChatPacket(
                globalIndex, sender, index, null, body, null, FilterMask.PASS_THROUGH, type);
    }

    /** The sections of a chunk as they are written. */
    public static FriendlyByteBuf sections(ClientboundLevelChunkWithLightPacket chunk) {
        return chunk.getChunkData().getReadBuffer();
    }
}
