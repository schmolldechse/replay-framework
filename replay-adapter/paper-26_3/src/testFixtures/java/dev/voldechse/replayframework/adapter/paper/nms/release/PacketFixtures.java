package dev.voldechse.replayframework.adapter.paper.nms.release;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor.PlaybackScope;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.ExpectedPacket;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.network.chat.SignedMessageBody;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;
import net.minecraft.network.protocol.game.VecDelta;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;

/** Packets the shared tests need and that Minecraft 26.3 builds in its own way. */
public final class PacketFixtures {

    /** The packets this version has beyond those every supported version has. */
    public static final List<ExpectedPacket> ADDED_PACKETS = List.of(
            ExpectedPacket.ephemeral("add_transient_block", PlaybackScope.SAFE),
            ExpectedPacket.stateful("post_effects", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("swing_animation", PlaybackScope.REWRITE_IDENTITIES));

    private PacketFixtures() {
    }

    /** A relative movement. The deltas are in 1/4096 block. */
    public static ClientboundMoveEntityPacket.Pos move(int entityId, int dx, int dy, int dz) {
        return new ClientboundMoveEntityPacket.Pos(
                entityId, new VecDelta.Linear((short) dx, (short) dy, (short) dz), true);
    }

    public static ClientboundEntityPositionSyncPacket positionSync(
            int entityId, Vec3 position, float yRot, float xRot, boolean onGround) {
        return new ClientboundEntityPositionSyncPacket(
                entityId, PositionPath.of(position), yRot, xRot, onGround);
    }

    /** The packet that shows an entity swinging its main hand. */
    public static Packet<?> armSwing(int entityId) {
        return new ClientboundSwingAnimationPacket(entityId, InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
    }

    /** An unsigned chat message everybody sees in full. */
    public static ClientboundPlayerChatPacket playerChat(
            int globalIndex, UUID sender, int index, SignedMessageBody.Packed body, ChatType.Bound type) {
        return new ClientboundPlayerChatPacket(
                globalIndex, sender, index, Optional.empty(), body, Optional.empty(), FilterMask.PASS_THROUGH, type);
    }

    /** The sections of a chunk as they are written. */
    public static FriendlyByteBuf sections(ClientboundLevelChunkWithLightPacket chunk) {
        return chunk.chunkData().getReadBuffer();
    }
}
